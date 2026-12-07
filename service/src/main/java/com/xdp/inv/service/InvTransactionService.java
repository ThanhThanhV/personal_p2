package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import io.vertx.core.json.Json;
import java.math.RoundingMode;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.dto.response.InvTransactionResponse;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.dto.response.ItemTransactionResponseDTO;
import com.xdp.inv.dto.response.PickItem;
import com.xdp.inv.dto.response.StockLimitInfoResponse;
import com.xdp.inv.handler.transaction.TransactionProcessor;
import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.external.PoItemUsageClient;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.inv.wms.operation.service.query.WmsPutAwayProgressService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_inv.sdk.dto.response.InfoResponse;
import com.xdp.scm_inv.sdk.dto.response.QuantitySummaryResponse;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.STATUS_NEW;
import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;

@Service
@Slf4j
public class InvTransactionService {

    private final WmsPutAwayProgressService putAwayProgressService;

    private final PoItemUsageClient poItemUsageClient;

    private final InvHeaderRepo invHeaderRepo;
    private final ReceiptExpiryService receiptExpiryService;
    private final InvHeaderWriter headerWriter;
    private final TransactionTemplate transactionTemplate;

    public InvTransactionService(
            WmsPutAwayProgressService putAwayProgressService,
            InvHeaderRepo invHeaderRepo,
            ReceiptExpiryService receiptExpiryService,
            PoItemUsageClient poItemUsageClient,
            InvHeaderWriter headerWriter,
            TransactionTemplate transactionTemplate
    ) {
        this.putAwayProgressService = putAwayProgressService;
        this.invHeaderRepo = invHeaderRepo;
        this.receiptExpiryService = receiptExpiryService;
        this.poItemUsageClient = poItemUsageClient;
        this.headerWriter = headerWriter;
        this.transactionTemplate = transactionTemplate;
    }

    @Autowired
    private LotTransactionRepo lotTransactionRepo;

    @Autowired
    private InvTransactionRepo invTransactionRepo;

    @Autowired
    private InvAccountingService invAccountingService;

    @Autowired
    private ConfigService configService;

    @Autowired
    private MdInventoryCatalog mdCatalog;




    @Autowired
    private UnitSharedService unitSharedService;

    @Autowired
    private RedisLockService redisLockService;

    private InvHeaderService getInvHeaderService() {
        return StaticContextAccessor.getBean(InvHeaderService.class);
    }

    private TransactionProcessor getTransactionProcessor() {
        return StaticContextAccessor.getBean(TransactionProcessor.class);
    }

    private LotService getLotService() {
        return StaticContextAccessor.getBean(LotService.class);
    }

    public InfoResponse processSave(RequestContext context, Long invHeaderId,
                                    TransactionRequest<InvTransactionDTO> request
    ) {
        InvHeader invHeader = getInvHeaderService().findById(context, invHeaderId);

        if (isProductionMaterial(invHeader)) {
            List<String> lockKeys = productionOrderLockKeys(
                    context,
                    invHeaderId,
                    request
            );
            if (!lockKeys.isEmpty()) {
                return redisLockService.executeMultiLock(
                        lockKeys,
                        () -> processSaveLocked(context, invHeaderId, request),
                        2,
                        100
                );
            }
        }

        return processSaveLocked(context, invHeaderId, request);
    }

    // Doc lai header sau khi da lay lock de khong dung snapshot trang thai cu.
    private InfoResponse processSaveLocked(
            RequestContext context,
            Long invHeaderId,
            TransactionRequest<InvTransactionDTO> request
    ) {
        return transactionTemplate.execute(status -> {
            InvHeader lockedHeader = getInvHeaderService().findById(context, invHeaderId);
            return processSaveInternal(context, lockedHeader, request);
        });
    }

    // Luu du lieu sau khi da lay du cac khoa nghiep vu can thiet.
    private InfoResponse processSaveInternal(
            RequestContext context,
            InvHeader invHeader,
            TransactionRequest<InvTransactionDTO> request
    ) {

        // Chi xoa duoc khi Header o trang thai MOI
        if (!Objects.equals(invHeader.getStatus(), STATUS_NEW)) {
            return InfoResponse.builder().build();
        }

        boolean isCancelDocument = ValidateUtils.isCancelDocument(invHeader.getTransaction(), invHeader.getRefType());
        if (isCancelDocument) {
            throw new BusinessException(ValidationCode.inv_header_validate_not_action_transaction_cancel_document);
        }

        for (InvTransactionDTO transaction : request.getTransactions()) {
            if (transaction.getSiteCode() == null) {
                throw new BusinessException("inv transaction validate required site_id");
            }
        }

        String transType = invHeader.getTransType().toUpperCase(Locale.ROOT);

        // Xu ly luu du lieu
        Map<Long, List<InfoMessageDTO>> infoMessages =
                getTransactionProcessor().process(context, transType, invHeader, request);

        InfoResponse response = invHeader.getStockLimit() != null
                ? new StockLimitInfoResponse(invHeader.getStockLimit())
                : InfoResponse.builder().build();
        if (ObjectUtils.isNotEmpty(infoMessages)) {
            response.setError(true);
            response.setInfoMessages(infoMessages);
        } else {
            receiptExpiryService.validateDraft(context, invHeader, false, false);
            // Chi tiết và HSD đều hợp lệ rồi mới chốt tổng tiền/metadata của Header một lần cuối.
            headerWriter.update(context, invHeader);
        }

        return response;
    }

    private boolean isProductionMaterial(InvHeader header) {
        if (header == null || header.getTransType() == null) {
            return false;
        }
        return ApplicationConstants.TransactionType.GI_MATERIAL.getValue()
                .equalsIgnoreCase(header.getTransType())
                || ApplicationConstants.TransactionType.GR_MATERIAL.getValue()
                .equalsIgnoreCase(header.getTransType());
    }

    // Khoa ca order cu va order moi de thao tac doi tham chieu van an toan.
    private List<String> productionOrderLockKeys(
            RequestContext context,
            Long invHeaderId,
            TransactionRequest<InvTransactionDTO> request
    ) {
        Set<Long> orderIds = new TreeSet<>();
        try (Stream<InvTransaction> stream = invTransactionRepo.findByCompanyIdAndInvHeaderId(
                context.getCompanyId(), invHeaderId)) {
            stream.map(InvTransaction::getPrdOrdId)
                    .filter(Objects::nonNull)
                    .forEach(orderIds::add);
        }
        if (request != null && request.getTransactions() != null) {
            request.getTransactions().stream()
                    .filter(Objects::nonNull)
                    .map(InvTransactionDTO::getPrdOrdId)
                    .filter(Objects::nonNull)
                    .forEach(orderIds::add);
        }
        return orderIds.stream()
                .map(orderId -> RedisLockService.LockKeyBuilder.productionOrder(
                        context.getCompanyId(), orderId))
                .toList();
    }

    @Transactional
    public void saveAll(List<InvTransaction> transactions) {
        invTransactionRepo.saveAll(transactions);
    }

    public AdjustTransactionDTO calculateAdjust(
            RequestContext context,
            AdjustTransactionDTO dto
    ) {
        if (ObjectUtils.isEmpty(dto)) {
            throw new BusinessException(ValidationCode.request_required);
        }

        String type = dto.getType();
        if (ObjectUtils.isEmpty(type)) {
            throw new BusinessException(ValidationCode.type_required);
        }

        String lotCode = dto.getLotCode();
        if (ObjectUtils.isNotEmpty(lotCode)) {
            LotMaster lotMaster = getLotService().getLotByCode(context, lotCode);
            dto.setLotAvailable(lotMaster.getAvailable());
            dto.setLotUnitCost(lotMaster.getUnitCost());
        }

        // Lay adjustType tu transaction
        String adjustType = ApplicationConstants.AdjustmentType.fromCode(type)
                .map(value -> value == ApplicationConstants.AdjustmentType.ADJ_IN
                        ? ApplicationConstants.Command.INCREASE.name()
                        : ApplicationConstants.Command.DECREASE.name())
                .orElse(StringUtils.EMPTY);

        // Dieu chinh Tang/Giam
        boolean increase = adjustType.equals(ApplicationConstants.Command.INCREASE.name());

        // Thong tin nhap
        BigDecimal inputQuantity = Optional.ofNullable(dto.getQuantity()).orElse(BigDecimal.ZERO);
        BigDecimal inputUnitCost = Optional.ofNullable(dto.getUnitCost()).orElse(BigDecimal.ZERO);

        // Thong tin lo
        BigDecimal lotAvailable = Optional.ofNullable(dto.getLotAvailable()).orElse(BigDecimal.ZERO); // So luong ton
        BigDecimal lotUnitCost = dto.getLotUnitCost(); // Don gia goc

        boolean invalid = (increase && inputUnitCost.compareTo(BigDecimal.ZERO) != 0)
                ? inputUnitCost.compareTo(lotUnitCost) <= 0   // Tang ---> Phai lon hon
                : inputUnitCost.compareTo(lotUnitCost) >= 0;  // Giam ---> Phai nho hon

        // Don gia tang phai lon hon don gia goc, don gia giam phai nho hon don gia goc
        if (invalid) {
            ApplicationConstants.ValidationCode validationCode = increase
                    ? ApplicationConstants.ValidationCode.transaction_validate_check_adjust_unit_cost_bigger_origin
                    : ApplicationConstants.ValidationCode.transaction_validate_check_adjust_unit_cost_smaller_origin;

            throw new BusinessException(validationCode);
        }

        // Gia tri dieu chinh tu so luong
        BigDecimal valueAdjustQuantity = lotUnitCost.multiply(inputQuantity);

        // Don gia dieu chinh ---> Neu inputUnitCost = 0 thì thi lay lotUnitCost
        BigDecimal adjustUnitCost = inputUnitCost.compareTo(BigDecimal.ZERO) == 0 ? lotUnitCost : inputUnitCost;

        // Don gia chenh lech moi
        BigDecimal newUnitCost = adjustUnitCost.subtract(lotUnitCost).abs();

        // So luong nhap moi
        BigDecimal factor = increase ? BigDecimal.ONE : BigDecimal.ONE.negate();

        BigDecimal newQuantity = lotAvailable.add(inputQuantity.multiply(factor));

        // Gia tri dieu chinh
        BigDecimal adjustDiffAmount = dto.getAdjustDiffAmount();
        if (ObjectUtils.isNotEmpty(adjustDiffAmount)) {
            // Don gia sau dieu chinh:
            // DC Tang: lotUnitCost + (adjustDiffAmount / (lotAvailable + inputQuantity))
            // DC Giam: lotUnitCost - (adjustDiffAmount / (lotAvailable - inputQuantity))

            // Dieu kien tang giam
            BigDecimal adjustFactor = increase ? BigDecimal.ONE : BigDecimal.ONE.negate();

            BigDecimal totalAvailable = lotAvailable
                    .add(inputQuantity)
                    .multiply(adjustFactor);

            BigDecimal costPerUnit = adjustDiffAmount.divide(totalAvailable, MathContext.DECIMAL128);

            BigDecimal unitCostAfterAdjust =
                    lotUnitCost.add(costPerUnit.multiply(adjustFactor));

            dto.setUnitCost(unitCostAfterAdjust);
        } else {
            adjustDiffAmount = newUnitCost.multiply(newQuantity).abs();
        }

        // Tong gia tri
        BigDecimal totalAmount = valueAdjustQuantity.add(adjustDiffAmount);

        // Gan vao dto
        dto.setAdjustDiffAmount(adjustDiffAmount);
        dto.setTotalAmount(totalAmount);

        return dto;
    }

    @Transactional(readOnly = true)
    public InvTransactionResponse getById(RequestContext context, Long id) {
        InvTransaction invTransaction = invTransactionRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(InvTransaction.class, id));

        List<InvAccounting> accounts = invAccountingService.findByItemTransaction(context, invTransaction);
        InvHeader header = getInvHeaderService().findById(context, invTransaction.getInvHeaderId());
        ItemDTO item = mdCatalog.itemsByIds(context, Set.of(invTransaction.getItemId()))
                .get(invTransaction.getItemId());
        List<PickItem> transactions = null;
        if (header.getTransaction().equals(ApplicationConstants.TransactionType.GI.name())) {
            // Cau hinh theo Hang hoa hoac Nha may
            boolean isCompany = configService.isCompany(context);
            // Get pick item if so
            transactions = lotTransactionRepo.findReservedByItemAndWarehouseV2(
                    context.getCompanyId(),
                    invTransaction.getId(),
                    invTransaction.getItemId(),
                    invTransaction.getWarehouseId(),
                    isCompany, item == null ? null : item.getPricingMethod()
            );
        }

        SiteDTO site = mdCatalog.sitesByIds(context, Set.of(invTransaction.getSiteId()))
                .get(invTransaction.getSiteId());

        WarehouseDTO warehouse = mdCatalog.warehousesByIds(context, Set.of(invTransaction.getWarehouseId()))
                .get(invTransaction.getWarehouseId());

        WarehouseLocationDTO location = invTransaction.getLocationId() == null ? null
                : mdCatalog.locationsByIds(context, Set.of(invTransaction.getLocationId()))
                .get(invTransaction.getLocationId());

        InvTransactionResponse response = InvTransactionResponse.of(
                invTransaction,
                item == null ? null : item.getCode(),
                site == null ? null : site.getCode(),
                warehouse == null ? null : warehouse.getCode(),
                location == null ? (warehouse == null ? null : warehouse.getCode()) : location.getCode(),
                accounts,
                transactions
        );
        if (invTransaction.getToSiteId() != null) {
            SiteDTO toSite = mdCatalog.sitesByIds(context, Set.of(invTransaction.getToSiteId()))
                    .get(invTransaction.getToSiteId());
            response.setToSiteCode(toSite == null ? null : toSite.getCode());
        }
        if (invTransaction.getToWarehouseId() != null) {
            WarehouseDTO toWarehouse = mdCatalog.warehousesByIds(context, Set.of(invTransaction.getToWarehouseId()))
                    .get(invTransaction.getToWarehouseId());
            response.setToWarehouseCode(toWarehouse == null ? null : toWarehouse.getCode());
        }
        if (invTransaction.getToLocationId() != null) {
            WarehouseLocationDTO toLocation = mdCatalog.locationsByIds(context, Set.of(invTransaction.getToLocationId()))
                    .get(invTransaction.getToLocationId());
            response.setToLocationCode(toLocation == null ? null : toLocation.getCode());
        }
        return response;
    }

    @Transactional(readOnly = true)
    public Map<Long, InvTransactionDTO> getMapDTOByIds(RequestContext context, Set<Long> ids, Set<Long> ignoreIds) {
        ignoreIds = ObjectUtils.isNotEmpty(ignoreIds) ? ignoreIds : Set.of(-1L);

        log.info("---> InvTransactionService.getMapDTOByIds() | cid=({}), recordIds=({}), deleteIds=({})",
                context.getCompanyId(), ids, ignoreIds);
        Map<Long, InvTransaction> snapshots = invTransactionRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), ids)
                .stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
        return mdCatalog.readCatalogRows(context, invTransactionRepo.getInvTransactionDTOsBy(context.getCompanyId(), ids, ignoreIds)).stream()
                .filter(Objects::nonNull)
                .peek(dto -> applyBaseSnapshot(dto, snapshots.get(dto.getId())))
                .collect(Collectors.toMap(InvTransactionDTO::getId, Function.identity(), (a, b) -> a));
    }

    @Transactional(readOnly = true)
    public Map<Long, List<InvTransactionDTO>> getMapDTOByHeaderIds(RequestContext context, Set<Long> headerIds) {
        return getListDTOByHeaderIds(context, headerIds).stream()
                .collect(Collectors.groupingBy(InvTransactionDTO::getHeaderId));
    }

    @Transactional(readOnly = true)
    public List<InvTransactionDTO> getListDTOByHeaderIds(RequestContext context, Set<Long> headerIds) {
        Map<Long, InvTransaction> snapshots = loadBaseSnapshots(context, headerIds);
        Map<Long, List<LotTransactionDTO>> lots;
        try (Stream<LotTransactionDTO> stream = lotTransactionRepo.findByHeaderIds(context.getCompanyId(), headerIds)) {
            lots = stream.collect(Collectors.groupingBy(LotTransactionDTO::getInvTransactionId));
        }
        List<InvTransactionDTO> rows;
        try (Stream<InvTransactionDTO> stream = invTransactionRepo.findByHeaderIds(context.getCompanyId(), headerIds)) {
            rows = stream.toList();
        }
        for (InvTransactionDTO row : rows) {
            applyBaseSnapshot(row, snapshots.get(row.getId()));
            row.setLotTransactions(lots.getOrDefault(row.getId(), List.of()));
        }
        mdCatalog.enrichCatalogRows(context, rows);
        return rows;
    }

    @Transactional(readOnly = true)
    public List<InvTransactionDTO> getListDTOByHeaderSnapshots(RequestContext context,
                                                               Map<Long, InvHeaderDTO> headers) {
        Map<Long, InvTransaction> snapshots = loadBaseSnapshots(context, headers.keySet());
        Map<Long, List<LotTransactionDTO>> lots;
        try (Stream<LotTransactionDTO> stream = lotTransactionRepo.findByHeaderIds(context.getCompanyId(), headers.keySet())) {
            lots = stream.collect(Collectors.groupingBy(LotTransactionDTO::getInvTransactionId));
        }
        List<InvTransactionDTO> rows;
        try (Stream<InvTransactionDTO> stream = invTransactionRepo.findWithUnwrittenHeaders(context.getCompanyId(), headers.keySet())) {
            rows = stream.toList();
        }
        for (InvTransactionDTO row : rows) {
            applyHeaderSnapshot(row, headers.get(row.getInvHeaderId()));
            applyBaseSnapshot(row, snapshots.get(row.getId()));
            row.setLotTransactions(lots.getOrDefault(row.getId(), List.of()));
        }
        // Gom cả transaction và lot con: mỗi loại danh mục chỉ lookup một batch/chunk.
        mdCatalog.enrichCatalogRows(context, rows);
        return rows;
    }

    public static void applyHeaderSnapshot(InvTransactionDTO row, InvHeaderDTO header) {
        row.setType(header.getType());
        row.setTransCode(header.getTransCode());
        row.setTransType(header.getTransType());
        row.setTransaction(header.getTransaction());
        row.setTransDate(header.getTransDate());
        row.setHeaderStatus(header.getStatus());
    }

    private Map<Long, InvTransaction> loadBaseSnapshots(
            RequestContext context,
            Set<Long> headerIds
    ) {
        return invTransactionRepo
                .findByCompanyIdAndInvHeaderIdIn(context.getCompanyId(), headerIds)
                .stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
    }

    private void applyBaseSnapshot(InvTransactionDTO dto, InvTransaction entity) {
        if (dto == null || entity == null) {
            return;
        }
        dto.setBaseQuantity(entity.getBaseQuantity());
        dto.setReceiptOrderQuantity(entity.getReceiptOrderQuantity());
        dto.setPickingExecutionId(entity.getPickingExecutionId());
        dto.setIsDiscountItem(entity.getIsDiscountItem());
        if (ObjectUtils.isNotEmpty(entity.getBaseUnit())) {
            dto.setUnitBase(entity.getBaseUnit());
        }
    }

    @Transactional(readOnly = true)
    public List<InvTransactionDTO> getTransferDetailsByHeaderId(
            RequestContext context,
            Long headerId
    ) {
        List<InvTransactionDTO> transactions;
        try (Stream<InvTransactionDTO> stream = invTransactionRepo.findTransferByHeaderIds(
                context.getCompanyId(),
                Set.of(headerId),
                ApplicationConstants.TransactionType.TRANSFER.getValue()
        )) {
            transactions = stream.toList();
        }
        if (transactions.isEmpty()) {
            return transactions;
        }

        Set<Long> transactionIds = transactions.stream()
                .map(InvTransactionDTO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, List<LotTransactionDTO>> lotsByTransaction;
        try (Stream<LotTransactionDTO> stream = lotTransactionRepo.findByHeaderIds(
                context.getCompanyId(), Set.of(headerId))) {
            lotsByTransaction = stream
                    .filter(row -> transactionIds.contains(row.getInvTransactionId()))
                    .collect(Collectors.groupingBy(LotTransactionDTO::getInvTransactionId));
        }
        Map<Long, List<InvAccountingDTO>> accountingByTransaction = invAccountingService
                .getDTOMapByTransactionIds(context, transactionIds);

        transactions.forEach(transaction -> {
            transaction.setLotTransactions(
                    lotsByTransaction.getOrDefault(transaction.getId(), List.of()));
            transaction.setInvAccountingDTOs(
                    accountingByTransaction.getOrDefault(transaction.getId(), List.of()));
        });
        mdCatalog.enrichCatalogRows(context, transactions);
        return transactions;
    }

    @Transactional(readOnly = true)
    public List<ItemTransactionResponseDTO> findByInvHeader(RequestContext context, Long invHeader) {
        List<ItemTransactionResponseDTO> list = invTransactionRepo.getByInvHeader(context.getCompanyId(), invHeader)
                .map(ItemTransactionResponseDTO::of)
                .toList();
        enrichItemTransactionResponseDTOs(context, list);
        return list;
    }

    @Transactional(readOnly = true)
    public List<ItemTransactionResponseDTO> findByInvHeaders(RequestContext context, Set<Long> invHeaders) {
        if (invHeaders == null || invHeaders.isEmpty()) {
            return Collections.emptyList();
        }
        List<ItemTransactionResponseDTO> list = invTransactionRepo.getByHeaders(context.getCompanyId(), invHeaders)
                .map(ItemTransactionResponseDTO::of)
                .toList();
        enrichItemTransactionResponseDTOs(context, list);
        return list;
    }

    @Transactional(readOnly = true)
    public Map<Long, List<ItemTransactionResponse>> getByHeaders(RequestContext context, Set<Long> invHeaders) {
        List<ItemTransactionResponseDTO> rows = findByInvHeaders(context, invHeaders);
        return rows.stream().map(row -> (ItemTransactionResponse) row)
                .collect(Collectors.groupingBy(ItemTransactionResponse::getInvHeaderId));
    }

    @Transactional(readOnly = true)
    public List<InvTransaction> findByItemCode(RequestContext context, String itemCode) {
        return invTransactionRepo.findByCatalogItemIds(context.getCompanyId(), mdCatalog.itemIdsByCodes(context, Set.of(itemCode)));
    }

    @Transactional(readOnly = true)
    public List<InvTransaction> findByHeaderId(RequestContext context, Long headerId) {
        try (Stream<InvTransaction> stream = invTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(),
                headerId)) {
            return stream.toList();
        }
    }

    @Transactional(readOnly = true)
    public Page<InvTransaction> getAll(RequestContext context, String keyword, Integer status, Pageable pageable) {
        Set<Long> itemIds = mdCatalog.itemIdsForSqlLike(context, null, keyword);
        return itemIds.isEmpty() ? Page.empty(pageable)
                : invTransactionRepo.findByCompanyId(context.getCompanyId(), itemIds, status, pageable);
    }

    @Transactional(readOnly = true)
    public Page<ItemTransactionResponseDTO> getInvHeaderBySearch(RequestContext context, Long invHeader,
            BasicSearch search, Pageable pageable) {
        Set<Long> storedItemIds = invTransactionRepo.findItemIdsByHeader(context.getCompanyId(), invHeader);
        Map<Long, ItemDTO> items = mdCatalog.itemsWithExchangesByIds(context, storedItemIds);
        Set<Long> matchingIds = matchingHeaderItems(storedItemIds, items, search);
        if (matchingIds.isEmpty()) return Page.empty(pageable);
        Page<ItemTransactionResponse> page = invTransactionRepo.findByCompanyIdAndInvHeader(
                context.getCompanyId(), invHeader, matchingIds, pageable);
        List<ItemTransactionResponseDTO> rows = page.stream().map(ItemTransactionResponseDTO::of).toList();
        enrichItemTransactionRows(context, rows, items);
        return new PageImpl<>(rows, pageable, page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public List<ItemTransactionResponseDTO> getInvHeaderByList(RequestContext context, Long invHeaderId, BasicSearch search) {
        Set<Long> storedItemIds = invTransactionRepo.findItemIdsByHeader(context.getCompanyId(), invHeaderId);
        Map<Long, ItemDTO> items = mdCatalog.itemsWithExchangesByIds(context, storedItemIds);
        Set<Long> matchingIds = matchingHeaderItems(storedItemIds, items, search);
        if (matchingIds.isEmpty()) return List.of();
        List<ItemTransactionResponseDTO> rows;
        try (Stream<ItemTransactionResponse> stream = invTransactionRepo.findByCompanyIdAndInvHeader(
                context.getCompanyId(), invHeaderId, matchingIds)) {
            rows = stream.map(ItemTransactionResponseDTO::of).toList();
        }
        enrichItemTransactionRows(context, rows, items);
        return rows;
    }

    public void enrichItemTransactionResponseDTOs(RequestContext context, List<ItemTransactionResponseDTO> rows) {
        if (rows.isEmpty()) return;
        Set<Long> itemIds = new HashSet<>();
        for (ItemTransactionResponseDTO row : rows) {
            if (row.getItemId() != null) itemIds.add(row.getItemId());
        }
        enrichItemTransactionRows(context, rows, mdCatalog.itemsWithExchangesByIds(context, itemIds));
    }

    private Set<Long> matchingHeaderItems(Set<Long> storedItemIds, Map<Long, ItemDTO> items, BasicSearch search) {
        Set<Long> result = new HashSet<>();
        for (Long itemId : storedItemIds) {
            ItemDTO item = items.get(itemId);
            // API đọc phải giữ dòng thiếu danh mục để người dùng thấy ID/snapshot và tra soát dữ liệu.
            if (item == null) {
                result.add(itemId);
                continue;
            }
            String text = Objects.toString(item.getCode(), "") + Objects.toString(item.getName(), "");
            if ((Integer.valueOf(-1).equals(search.getStatus()) || Objects.equals(item.getStatus(), search.getStatus()))
                    && ("#".equals(search.getKeyword()) || mdCatalog.sqlContains(text, Objects.toString(search.getKeyword(), "")))) {
                result.add(item.getId());
            }
        }
        return result;
    }

    private void enrichItemTransactionRows(RequestContext context, List<ItemTransactionResponseDTO> rows,
            Map<Long, ItemDTO> items) {
        if (rows.isEmpty()) return;
        enrichPutAwayProgress(context, rows);
        mdCatalog.enrichCatalogRows(context, rows, items);
        List<UnitInfo> units = unitSharedService.getAllUnitInfoByCompany(context.getCompanyId(), "all", 1);
        Map<String, String> unitNames = units == null ? Map.of() : units.stream()
                .filter(unit -> unit.getCode() != null)
                .collect(Collectors.toMap(UnitInfo::getCode, UnitInfo::getName, (first, second) -> first));
        Map<Long, LinkedHashMap<String, BigDecimal>> ratesByItem = new HashMap<>();
        Comparator<ItemExchangeDTO> latestFirst = Comparator
                .comparing(ItemExchangeDTO::getModifiedDate, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(ItemExchangeDTO::getId, Comparator.nullsLast(Comparator.reverseOrder()));
        for (ItemDTO item : items.values()) {
            LinkedHashMap<String, BigDecimal> rates = new LinkedHashMap<>();
            rates.put(item.getUnit(), BigDecimal.ONE);
            if (item.getExchanges() != null) {
                item.getExchanges().stream().filter(exchange -> Integer.valueOf(1).equals(exchange.getStatus())
                        && exchange.getFromUnit() != null && !exchange.getFromUnit().equals(item.getUnit())
                        && Objects.equals(exchange.getToUnit(), item.getUnit()))
                        .sorted(Comparator.comparing(ItemExchangeDTO::getFromUnit).thenComparing(latestFirst))
                        .forEach(exchange -> rates.putIfAbsent(exchange.getFromUnit(),
                                exchange.getRate() == null ? BigDecimal.ONE : exchange.getRate()));
            }
            ratesByItem.put(item.getId(), rates);
        }
        for (ItemTransactionResponseDTO row : rows) {
            if (row.getUnit() != null && unitNames.containsKey(row.getUnit())) row.setUnitName(unitNames.get(row.getUnit()));
            // Native endpoint có snapshot available; projection đọc thông thường giữ contract exchanges null.
            if (row.getAvailable() == null) continue;
            LinkedHashMap<String, BigDecimal> rates = ratesByItem.get(row.getItemId());
            if (rates == null) continue;
            List<Map<String, Object>> infos = new ArrayList<>();
            rates.forEach((unit, rate) -> {
                Map<String, Object> info = new LinkedHashMap<>();
                info.put("unit", unit);
                info.put("rate", rate);
                info.put("available", rate.signum() == 0 ? null : row.getAvailable().divide(rate, 16, RoundingMode.HALF_UP));
                infos.add(info);
            });
            row.setExchanges(Json.encode(rates.keySet()));
            row.setInfoExchanges(Json.encode(infos));
        }
    }

    public void enrichPoQuantity(
            RequestContext context,
            String refCode,
            List<ItemTransactionResponseDTO> list) {

        Long grHeaderId = poItemUsageClient.searchGrHeaderId(context, refCode);
        if (refCode == null || grHeaderId == null || ObjectUtils.isEmpty(list)) {
            return;
        }

        // Lấy danh sách giao dịch GR từ PO service
        List<Map<String, Object>> poItems = poItemUsageClient.getGrTransactionHeader(context, grHeaderId);

        if (ObjectUtils.isEmpty(poItems)) {
            return;
        }

        // Map itemCode -> quantity từ PO service
        Map<String, BigDecimal> poQuantityMap = new HashMap<>();

        for (Map<String, Object> item : poItems) {
            String itemCode = (String) item.get("itemCode");

            if (itemCode == null || itemCode.isBlank()) {
                continue;
            }

            Object quantityValue = item.get("quantity");

            BigDecimal quantity = quantityValue == null
                    ? BigDecimal.ZERO
                    : new BigDecimal(quantityValue.toString());

            // Nếu trùng itemCode thì cộng số lượng các dòng
            poQuantityMap.merge(itemCode, quantity, BigDecimal::add);
        }

        // Gán số lượng PO vào từng ItemTransactionResponseDTO
        for (ItemTransactionResponseDTO dto : list) {
            if (dto.getItemCode() == null) {
                continue;
            }

            BigDecimal poQuantity = poQuantityMap.get(dto.getItemCode());

            if (poQuantity != null) {
                dto.setPoQuantity(poQuantity);
            }
        }
    }

    private <T> T getByCode(Map<String, T> values, String code) {
        return code == null ? null : values.get(code);
    }

    private void addCodes(Set<String> target, String... codes) {
        for (String code : codes) {
            if (org.apache.commons.lang3.StringUtils.isNotEmpty(code)) {
                target.add(code);
            }
        }
    }

    private void enrichPutAwayProgress(
            RequestContext context,
            List<ItemTransactionResponseDTO> transactions
    ) {
        Set<Long> headerIds = transactions.stream()
                .map(ItemTransactionResponseDTO::getInvHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (headerIds.isEmpty()) {
            return;
        }

        Set<Long> grHeaderIds;
        try (Stream<InvHeader> headers =
                     invHeaderRepo.findByIds(context.getCompanyId(), headerIds)) {
            grHeaderIds = headers
                    .filter(header -> ApplicationConstants.TransactionType.GR.getValue()
                            .equalsIgnoreCase(header.getTransaction()))
                    .map(InvHeader::getId)
                    .collect(Collectors.toSet());
        }
        if (grHeaderIds.isEmpty()) {
            return;
        }

        List<ItemTransactionResponseDTO> grTransactions = transactions.stream()
                .filter(transaction -> grHeaderIds.contains(transaction.getInvHeaderId()))
                .toList();
        Set<Long> transactionIds = grTransactions.stream()
                .map(ItemTransactionResponseDTO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, WmsPutAwayProgressService.PutAwayProgress> progressByTransaction =
                putAwayProgressService.getByTransactionIds(
                        context.getCompanyId(),
                        transactionIds
                );

        grTransactions.forEach(transaction -> {
            WmsPutAwayProgressService.PutAwayProgress progress =
                    progressByTransaction.get(transaction.getId());
            BigDecimal planned = progress != null
                    ? progress.plannedQuantity()
                    : BigDecimal.ZERO;
            BigDecimal executed = progress != null
                    ? progress.executedQuantity()
                    : BigDecimal.ZERO;
            BigDecimal received = transaction.getQuantity() != null
                    ? transaction.getQuantity()
                    : BigDecimal.ZERO;

            transaction.setPlannedPutAwayQuantity(planned);
            transaction.setPutAwayQuantity(executed);
            transaction.setRemainingPutAwayQuantity(
                    received.subtract(executed).max(BigDecimal.ZERO)
            );
        });
    }

    @Transactional(readOnly = true)
    public List<InvTransactionDTO> getListByRefCode(
            RequestContext context,
            BasicSearch search
    ) {
        try (Stream<InvTransactionDTO> invStream =
                     invTransactionRepo.getListByRefCode(context.getCompanyId(), search.getRefCodes(),
                             search.getStatus())) {

            List<InvTransactionDTO> transactions = invStream.toList();

            if (transactions.isEmpty()) {
                return transactions;
            }

            Set<Long> transactionIds = transactions.stream()
                    .map(InvTransactionDTO::getId)
                    .collect(Collectors.toSet());

            // Du lieu Lot Transaction
            Map<Long, List<LotTransactionDTO>> lotByTransactionId;
            try (Stream<LotTransactionDTO> lotStream =
                         lotTransactionRepo.getLotTransactionBy(context.getCompanyId(), transactionIds)) {

                lotByTransactionId = lotStream
                        .collect(Collectors.groupingBy(LotTransactionDTO::getInvTransactionId, Collectors.toList()));
            }

            transactions.forEach(
                    tx -> tx.setLotTransactions(lotByTransactionId.getOrDefault(tx.getId(), Collections.emptyList())));

            mdCatalog.enrichCatalogRows(context, transactions);
        return transactions;
        }
    }

    @Transactional(readOnly = true)
    public List<QuantitySummaryDTO> getQuantitySummary(
            RequestContext context,
            BasicSearch search
    ) {
        try (Stream<QuantitySummaryResponse> stream =
                     invTransactionRepo.getQuantitySummaryBy(
                             context.getCompanyId(),
                             search.getStatus(),
                             search.getTransaction(),
                             search.getRefCodes()
                     )) {

            return stream.map(QuantitySummaryDTO::toDTO).toList();
        }
    }

    @Transactional(readOnly = true)
    public Page<InvTransaction> getAllByItemCode(RequestContext context, String itemCode, String keyword, Integer status, Pageable pageable) {
        Set<Long> ids = mdCatalog.itemIdsByCodes(context, Set.of(itemCode));
        Set<Long> matchingIds = mdCatalog.itemIdsForSqlLike(context, null, keyword);
        return matchingIds.isEmpty() ? Page.empty(pageable)
                : invTransactionRepo.findByCatalogItemIds(context.getCompanyId(), ids, matchingIds, status, pageable);
    }

    @Transactional(readOnly = true)
    public List<ItemTransactionResponse> findByInvoiceNo(RequestContext context, String invoiceNo) {
        InvHeader invHeader = getInvHeaderService().findByInvoiceNo(context, invoiceNo);
        if (invHeader.getId() == null) {
            return Collections.emptyList();
        }
        return findByInvHeader(context, invHeader.getId()).stream().map(row -> (ItemTransactionResponse) row).toList();
    }

}
