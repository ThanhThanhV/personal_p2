package com.xdp.inv.service;

import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.LotActionInfo;
import com.xdp.inv.dto.request.*;
import com.xdp.inv.dto.response.LotBasicResponse;
import com.xdp.inv.dto.response.LotMasterResponse;
import com.xdp.inv.dto.response.RefTransactionResponse;
import com.xdp.inv.dto.search.LotItemSearch;
import com.xdp.inv.dto.search.LotTransactionSearch;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotHistoryRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.support.SupportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.EntityNotFoundException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.response.LotInventoryResponse;
import com.xdp.scm_inv.sdk.dto.search.LotSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.GenCodeType;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.utils.ApplicationConstants.StorageRole;
import com.xdp.md.sdk.utils.ApplicationConstants.StoragePermission;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.xdp.inv.utils.ValidateUtils.handleError;
import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Service
@RegisterReflectionForBinding({LotMasterResponse.class, LotMasterRequest.class})
@RequiredArgsConstructor
@Slf4j
public class LotService {

    private final InvHeaderService invHeaderService;

    private final LotMasterRepo lotMasterRepo;
    private final LotHistoryRepo lotHistoryRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final ItemWarehouseRepo itemWarehouseRepo;
    private final MdItemExchangeService mdItemExchangeService;
    private final MdInventoryCatalog mdCatalog;
    private final SupportService supportService;
    private final RedisLockService locks;
    private final InvHeaderRepo invHeaderRepo;

    public void lockLotDates(RequestContext context, Set<Long> ids) {
        if (!ids.isEmpty())
            locks.acquireItemLocksUntilTransactionCompletion(ids.stream()
                    .map(id -> RedisLockService.LockKeyBuilder.lot(context.getCompanyId(), id)).sorted().toList());
    }

    @Transactional(readOnly = true)
    public LotMasterDTO findById(RequestContext context, Long id) {
        LotMasterDTO row = lotMasterRepo.findById(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(LotMasterDTO.class, id));
        mdCatalog.enrichCatalogRows(context, List.of(row));
        return row;
    }

    /**
     * Giá chuẩn của cost layer được lấy từ biến động đầu tiên của lô.
     * fallback chỉ phục vụ dữ liệu cũ được tạo trước khi có cột snapshot.
     */
    @Transactional(readOnly = true)
    public BigDecimal getStandardCostSnapshot(
            RequestContext context, Long lotId, BigDecimal legacyFallback) {
        if (lotId == null) {
            return legacyFallback;
        }
        try (Stream<LotTransaction> rows = lotTransactionRepo.findStandardCostSnapshotsByLotIds(
                context.getCompanyId(), Set.of(lotId))) {
            return rows.map(LotTransaction::getStandardCost)
                    .filter(Objects::nonNull)
                    .findFirst()
                    .orElse(legacyFallback);
        }
    }

    @Transactional
    public LotMaster update(RequestContext context, Long id, LotMasterDTO dto) {
        LotMaster entity = lotMasterRepo.getById(context.getCompanyId(), id)
                .orElseThrow(() -> new EntityNotFoundException(LotMasterDTO.class, id));

        if ((dto.getReceiverDate() != null && !Objects.equals(dto.getReceiverDate(), entity.getReceiverDate()))
                || (dto.getExpiredDate() != null && !Objects.equals(dto.getExpiredDate(), entity.getExpiredDate()))
                || (dto.getManufacturedAt() != null
                && !Objects.equals(dto.getManufacturedAt(), entity.getManufacturedAt()))) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.lot_master_protected_date_immutable);
        }

        entity.update(context, dto);

        return lotMasterRepo.save(entity);
    }

    @Transactional
    public void createLotsFromInvHeader(RequestContext context, InvHeader invHeader) {
        if (Set.of(ApplicationConstants.TransactionType.TRANSFER.name(), ApplicationConstants.TransactionType.ADJ
                        .name())
                .contains(invHeader.getTransaction())) {
            return;
        }
        // Đường xóa lô AUTO cũ không được xóa master MANUAL đang dùng chung.
        List<InvTransactionDTO> lines = invHeaderService.getById(context, invHeader.getId()).getTransactions();
        if (lines != null) {
            for (InvTransactionDTO line : lines) {
                if (Boolean.TRUE.equals(line.getUseManualLot())) {
                    throw new BusinessException(ValidationCode.lot_policy_catalog_not_eligible);
                }
                ReceiptExpiryPolicy.validateStored(line, invHeader.getTransDate());
            }
        }
        removeAllLot(context, invHeader.getId());
        List<LotMasterRequest> itemTransactions = lotMasterRepo.findItemTransactionsForLot(context.getCompanyId(), invHeader.getId());
        mdCatalog.enrichCatalogRows(context, itemTransactions);
        itemTransactions = itemTransactions.stream().filter(row -> Integer.valueOf(1).equals(row.getCatalogItemStatus())).toList();
        List<LotHistory> histories = new ArrayList<>();
        if (itemTransactions.isEmpty()) {
            throw new BusinessException(ValidationCode.lot_item_not_found);
        }
        List<LotMaster> lotMasters = new ArrayList<>();
        Map<String, ItemDTO> lotItems = mdCatalog.itemsWithExchangesByCodes(context, itemTransactions.stream()
                .filter(line -> !Objects.equals(line.getBaseUnit(), line.getUnit()))
                .map(LotMasterRequest::getItemCode).filter(Objects::nonNull).collect(Collectors.toSet()));
        itemTransactions.forEach(transaction -> {
            String lotCode = generateCode(context, transaction);

            LotMaster lotMaster = LotMaster.createLotMaster(context, transaction, lotCode);

            if (!transaction.getBaseUnit().equals(transaction.getUnit())) {
                BigDecimal baseQuantity = mdItemExchangeService.convertQuantity(
                        context,
                        transaction.getItemCode(),
                        transaction.getUnit(),
                        transaction.getBaseUnit(),
                        transaction.getQuantity(), lotItems.get(transaction.getItemCode()));

                lotMaster.setQuantity(baseQuantity);
                lotMaster.setUnit(transaction.getBaseUnit());

                BigDecimal totalAmount = Optional.ofNullable(transaction.getTotalAmount())
                        .orElse(BigDecimal.ZERO);

                BigDecimal unitCost = baseQuantity.compareTo(BigDecimal.ZERO) > 0
                        ? totalAmount.divide(baseQuantity, MathContext.DECIMAL64)
                        : BigDecimal.ZERO;

                lotMaster.setUnitCost(unitCost);
            }

            histories.add(lotMaster.createHistory(
                    context,
                    InvTransaction.class.getSimpleName(),
                    transaction.getId()));

            lotMasters.add(lotMaster);
        });

        // Luu du lieu
        lotMasterRepo.saveAll(lotMasters);
        lotHistoryRepo.saveAll(histories);
    }

    @Transactional
    public void createLotsFromInvHeader(RequestContext context, Long invHeaderId) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);
        createLotsFromInvHeader(context, invHeader);
    }

    /**
     * Tìm kiếm lots theo warehouse theo paging với các bộ lọc tùy chọn
     */
    @Transactional(readOnly = true)
    /** Giai đoạn 2: giữ hàm cũ để đối chiếu.
    public Page<LotMasterResponse> search(RequestContext context, LotSearch search, Pageable pageable) {
        search.normalize();
        if (ObjectUtils.isNotEmpty(search.getSiteCode()) && !"#".equals(search.getSiteCode())) {
            search.setSiteCodes(Set.of(search.getSiteCode()));
        }

        if (ObjectUtils.isNotEmpty(search.getWarehouseCode()) && !"#".equals(search.getWarehouseCode())) {
            search.setWarehouseCodes(Set.of(search.getWarehouseCode()));
        }

        return lotMasterRepo.search(
                context.getCompanyId(),
                context.getRequester(),
                search.getKeyword(),
                search.getSiteCodes(),
                search.getWarehouseCodes(),
                search.getLocationCode(),
                search.getLotCode(),
                search.getItemCode(),
                search.getItemCodes(),
                search.getFromExpired(),
                search.getToExpired(),
                search.getFromUnitCost(),
                search.getToUnitCost(),
                search.getStatus(),
                search.getSiteIds(),
                search.getWarehouseIds(),
                pageable
        );
    }
     */
    public Page<LotMasterResponse> search(RequestContext context, LotSearch search, Pageable pageable) {
        search.normalize();
        Set<String> siteCodes = mdCatalog.unfilteredText(search.getSiteCode())
                ? search.getSiteCodes() : Set.of(search.getSiteCode());
        Set<String> warehouseCodes = mdCatalog.unfilteredText(search.getWarehouseCode())
                ? search.getWarehouseCodes() : Set.of(search.getWarehouseCode());
        Set<Long> siteIds = intersectCatalogIds(search.getSiteIds(), catalogFilter(context, "site", siteCodes));
        Set<Long> warehouseIds = intersectCatalogIds(search.getWarehouseIds(), catalogFilter(context, "warehouse", warehouseCodes));
        Set<Long> itemIds = catalogFilter(context, "item", search.getItemCodes());
        Set<Long> locationIds = mdCatalog.unfilteredText(search.getLocationCode()) ? Set.of(-1L)
                : mdCatalog.locationIdsByCodes(context, Set.of(search.getLocationCode()));
        List<SiteDTO> sites = siteIds.contains(-1L) ? mdCatalog.allSites(context)
                : new ArrayList<>(mdCatalog.sitesByIds(context, siteIds).values());
        Map<Long, String> roles = mdCatalog.siteRoles(context, sites.stream().map(SiteDTO::getId).collect(Collectors.toSet()));
        Set<Long> readAllSites = new HashSet<>();
        Set<Long> readOwnSites = new HashSet<>();
        for (SiteDTO site : sites) {
            String role = roles.get(site.getId());
            if (StorageRole.admin.name().equals(role) || StorageRole.member.name().equals(role)
                    && StoragePermission.READ_GROUP.name().equals(site.getPermission())) readAllSites.add(site.getId());
            else if (StorageRole.member.name().equals(role)
                    && StoragePermission.READ_ONLY.name().equals(site.getPermission())) readOwnSites.add(site.getId());
        }
        if (readAllSites.isEmpty() && readOwnSites.isEmpty()) return Page.empty(pageable);
        List<LotMasterResponse> rows;
        try (Stream<LotMaster> stream = lotMasterRepo.streamSearchCandidates(context.getCompanyId(), context.getRequester(),
                itemIds, siteIds, warehouseIds, locationIds, Set.of("#"), search.getLotCode(), search.getFromExpired(),
                search.getToExpired(), search.getFromUnitCost(), search.getToUnitCost(), search.getStatus(),
                idsOrNoMatch(readAllSites), idsOrNoMatch(readOwnSites))) {
            rows = stream.map(lot -> MapperUtils.copy(lot, new LotMasterResponse())).toList();
        }
        mdCatalog.enrichCatalogRows(context, rows);
        List<LotMasterResponse> matches = rows.stream().filter(row ->
                (mdCatalog.unfilteredText(search.getKeyword()) || mdCatalog.sqlContains(joinCatalog(row.getCode(), row.getItemCode(),
                        row.getItemName(), row.getSiteCode(), row.getSiteName(), row.getWarehouseCode(), row.getWarehouseName(),
                        row.getLocationCode(), row.getLocationName()), search.getKeyword()))
                && (mdCatalog.unfilteredText(search.getItemCode())
                        || mdCatalog.sqlContains(joinCatalog(row.getItemCode(), row.getItemName()), search.getItemCode()))).toList();
        // Search cũ hiển thị path, nhưng keyword chỉ tìm tên vị trí; map path sau lọc để không đổi kết quả.
        Page<LotMasterResponse> page = catalogPage(matches, pageable);
        page.forEach(row -> {
            if (row.getLocationPathName() != null) row.setLocationName(row.getLocationPathName().replace("||", " > "));
        });
        return page;
    }


    public void removeAllLot(RequestContext context, Long invHeaderId) {
        lotMasterRepo.deleteByInvHeaderId(context.getCompanyId(), invHeaderId);
    }

    /**
     * Generate item code using CategoryInfo for clear category handling
     */
    public String generateCode(RequestContext context, LotMasterRequest request) {
        try {
            return generateCode(context, Map.of(GenCodeType.ITEM.getValue(), request.getItemCode()));
        } catch (Exception e) {
            throw new BusinessException(ValidationCode.code_generator_not_found);
        }
    }

    public String generateCode(RequestContext context, LotMaster request) {
        try {
            ItemDTO item = mdCatalog.itemsByIds(context, Set.of(request.getItemId()))
                    .get(request.getItemId());
            if (item == null) {
                throw new BusinessException(ValidationCode.item_code_invalid);
            }
            return generateCode(context, Map.of(GenCodeType.ITEM.getValue(), item.getCode()));
        } catch (Exception e) {
            throw new BusinessException(ValidationCode.code_generator_not_found);
        }
    }

    protected String generateCode(RequestContext context, Map<String, Object> request) {
        try {
            return supportService.generateCode(
                    context,
                    ApplicationConstants.EntityType.lot,
                    null,
                    request
            );
            // return codeGeneratorService.generateCode(context, "Lot", null, request);
        } catch (Exception e) {
            throw new BusinessException(ValidationCode.code_generator_not_found);
        }
    }

    /**
     * Tách lot thành nhiều lot nhỏ hơn từ nhiều nguồn
     */
    @Transactional
    public Map<String, Object> splitLots(RequestContext context, boolean showError, List<LotSplitRequest> requests) {
        // Validate split sources
        if (ObjectUtils.isEmpty(requests)) {
            throw new BusinessException(ValidationCode.lot_master_validate_required_data_split);
        }
        Map<Long, Object> errors = new HashMap<>();
        Map<Long, LotSplitRequest> splitRequestMap = requests.stream().collect(Collectors.toMap(LotSplitRequest::getId, item -> item));
        List<LotMaster> lotMasters = new ArrayList<>();
        List<LotHistory> lotHistories = new ArrayList<>();

        lotMasterRepo.getAllLotBy(context.getCompanyId(), splitRequestMap.keySet()).forEach(sourceLot -> {
            LotSplitRequest splitRequest = splitRequestMap.get(sourceLot.getId());
            splitRequest.setQuantity(sourceLot.getAvailable());
            splitRequest.calculateQuantities();
            if (splitRequest.getRemainder().compareTo(BigDecimal.ZERO) < 0) {
                handleError(errors, sourceLot.getId(), "quantity", ValidationCode.lot_master_validate_not_enough_quantity, showError);
                return;
            }
            // Create split lot master
            List<LotMaster> splitLots = splitLotMaster(context, errors, sourceLot, splitRequest, showError, lotHistories);
            lotMasters.addAll(splitLots);
            lotMasters.add(sourceLot);
        });

        if (!errors.isEmpty()) {
            return Map.of("errors", errors);
        }
        // Luu du lieu LotMasters va LotHistories
        lotMasterRepo.saveAll(lotMasters);
        lotHistoryRepo.saveAll(lotHistories);
        return Map.of();
    }

    public List<LotMaster> splitLotMaster(
            RequestContext context,
            Map<Long, Object> errors,
            LotMaster sourceLot,
            LotSplitRequest request,
            boolean showError,
            List<LotHistory> lotHistories
    ) {
        List<LotMaster> lotMasters = new ArrayList<>();
        AtomicLong index = new AtomicLong(sourceLot.getIndex());
        // Tao ra lich su truoc khi tach lo
        // LotActionInfo lotActionDec = LotActionInfo.createSplit(ApplicationConstants.Command.DECREASE);
        // lotHistories.add(LotHistory.createHistoryDes(context, lotActionDec, sourceLot));
        request.getItems().forEach(item -> {
            LotMaster targetLot = LotMaster.splitLotMaster(context, sourceLot, item, index.incrementAndGet());
            String code = generateCode(context, targetLot);
            targetLot.setCode(code);
            lotMasters.add(targetLot);
            sourceLot.splitTo(context, errors, targetLot, item, showError, lotHistories);
        });
        return lotMasters;
    }

    @Transactional(readOnly = true)
    public LotMaster getLotById(RequestContext context, Long id) throws BusinessException {
        return lotMasterRepo.getById(context.getCompanyId(), id).orElseThrow(() -> new BusinessException(ValidationCode.lot_not_found));
    }

    @Transactional(readOnly = true)
    public LotMaster getLotByCode(RequestContext context, String code) throws BusinessException {
        return lotMasterRepo.findByCompanyIdAndCode(context.getCompanyId(), code).orElseThrow(() -> new BusinessException(ValidationCode.lot_not_found));
    }

    @Transactional(readOnly = true)
    public Stream<LotMaster> findByCodes(RequestContext context, Set<String> codes) throws BusinessException {
        return lotMasterRepo.findByCompanyIdAndCodeIn(context.getCompanyId(), codes);
    }

    @Transactional(readOnly = true)
    public Stream<LotMaster> findByIdsMobile(RequestContext context, Set<Long> ids) throws BusinessException {
        return lotMasterRepo.findByCompanyIdAndIdIn(context.getCompanyId(), ids);
    }

    @Transactional(readOnly = true)
    public List<LotMaster> getLotByIds(RequestContext context, String warehouseCode, Set<Long> ids) throws BusinessException {
        try (Stream<LotMaster> rows = lotMasterRepo.streamByIdsAndWarehouses(context.getCompanyId(),
                mdCatalog.warehouseIdsByCodes(context, Set.of(warehouseCode)), ids)) {
            return rows.toList();
        }
    }

    @Transactional(readOnly = true)
    public Stream<LotMaster> findByIds(RequestContext context, String warehouseCode, Set<Long> ids) throws BusinessException {
        return lotMasterRepo.streamByIdsAndWarehouses(context.getCompanyId(),
                "#".equals(warehouseCode) ? Set.of(-1L) : mdCatalog.warehouseIdsByCodes(context, Set.of(warehouseCode)), ids);
    }

    /**
     * Transfer nhiều lot với số lượng khác nhau về target lot
     */
    @Transactional
    public void transferLots(RequestContext context, LotTransferRequest request) {
        if (ObjectUtils.isEmpty(request)) {
            throw new BusinessException(ValidationCode.lot_master_validate_required_data_transfer);
        }
        if (request.getSources().size() < 2) {
            throw new BusinessException(ValidationCode.lot_master_validate_required_minimum_merge);
        }
        Set<Long> itemIds = new HashSet<>();
        List<LotHistory> lotHistories = new ArrayList<>();

        // Lay thong tin ID dieu chuyen den
        Long targetId = request.getTarget();

        Map<Long, TransferItem> sourceMapping = request.getSources().stream()
                .collect(Collectors.toMap(TransferItem::getId, Function.identity()));

        // Lay danh sach cac lo can dieu chuyen (Map du lieu kha dung cu)
        List<LotMaster> lotSources = lotMasterRepo.getAllLotBy(context.getCompanyId(), sourceMapping.keySet())
                .peek(item -> item.setOldAvailable(item.getAvailable()))
                .collect(Collectors.toList());

        // Validate thong tin lot
        validateLotsCompatibility(lotSources);

        // Lay du lieu Header
        Set<Long> headerIds = lotSources.stream().map(LotMaster::getInvHeaderId).filter(ObjectUtils::isNotEmpty).collect(Collectors.toSet());
        if (ObjectUtils.isNotEmpty(targetId)) {
            headerIds.add(targetId);
        }
        Map<Long, InvHeader> headerByMap = invHeaderService
                .findByIds(context, headerIds)
                .collect(Collectors.toMap(InvHeader::getId, Function.identity()));

        List<LotMaster> processLotSource = lotSources
                .stream()
                .filter(lot -> !Objects.equals(lot.getId(), targetId))
                .toList();

        // Cap nhap hoac tao moi Lot
        LotMaster lotTarget = getOrCreateTargetLotForTransfer(context, request.getTarget(), processLotSource);
        itemIds.add(lotTarget.getItemId());

        // Du lieu Lot can chuyen
        Map<Long, BigDecimal> transferQuantityByMap = new HashMap<>();

        // Tao giao dich dieu chuyen
        processLotSource.forEach(lotSource -> {
            TransferItem transferItem = sourceMapping.get(lotSource.getId());
            // Tinh toan So luong transfer dua tren type (UNIT hoac PERCENT)
            BigDecimal transferQuantity = calculateTransferQuantity(lotSource, transferItem);
            BigDecimal available = Optional.ofNullable(lotSource.getAvailable()).orElse(BigDecimal.ZERO);

            if (available.compareTo(transferQuantity) < 0) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity_transfer);
            }

            BigDecimal newUnitCost = calculateTransferUnitCost(processLotSource, sourceMapping, request.getPriceMethod());
            if (newUnitCost == null) {
                newUnitCost = lotSource.getUnitCost();
            }
            // Tao lich su cho lot nguon
            if (ObjectUtils.isEmpty(lotSource.getInvHeaderId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_found_header_id, lotSource.getCode());
            }
            InvHeader invHeader = headerByMap.get(lotSource.getInvHeaderId());
            lotHistories.addAll(lotSource.transferTo(context, transferQuantity, newUnitCost, lotTarget, invHeader));
            itemIds.add(lotSource.getItemId());
            transferQuantityByMap.merge(lotTarget.getId(), transferQuantity, BigDecimal::add);
        });
        if (itemIds.size() > 1) {
            throw new BusinessException(ValidationCode.lot_merge_incompatible);
        }

        // Lay nguon lich su
        List<Long> sourceHisIds = lotHistories.stream().map(LotHistory::getId).toList();

        // Tao lich su cho lot dich
        LotActionInfo lotActionInc = LotActionInfo.createMerge(ApplicationConstants.Command.INCREASE);
        if (lotTarget.isNew()) {
            InvHeader invHeader = invHeaderService.cloneForMergeLot(context, lotTarget);
            // Xu ly tao Lich su lo dich duoc tao mo
            LotHistory history = LotHistory.buildHistory(context, lotTarget, invHeader, lotActionInc);
            history.setSourceHisIds(sourceHisIds);
            lotHistories.add(history);
        } else {
            // Xu ly tao Lich su lo dich khi la cap nhap chuyen so luong tang len
            InvHeader invHeader = headerByMap.get(lotTarget.getInvHeaderId());
            if (ObjectUtils.isEmpty(invHeader)) {
                invHeader = invHeaderService.findById(context, lotTarget.getInvHeaderId());
            }

            if (ObjectUtils.isEmpty(invHeader)) {
                throw new BusinessException(ValidationCode.inv_header_validate_not_found);
            }

            BigDecimal quantityTransfer = transferQuantityByMap.get(lotTarget.getId());
            if (ObjectUtils.isEmpty(quantityTransfer)) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity_transfer);
            }

            LotHistory history = LotHistory.buildHistory(context, lotTarget, invHeader, lotActionInc, quantityTransfer);
            history.setSourceHisIds(sourceHisIds);
            lotHistories.add(history);
        }

        lotMasterRepo.save(lotTarget);
        lotMasterRepo.saveAll(processLotSource);
        // Lưu các LotDetail đã tạo trước đó
        lotHistoryRepo.saveAll(lotHistories);
    }

    /**
     * Tìm kiếm tất cả lot theo invHeader
     */
    /** Giai đoạn 2: giữ hàm cũ để đối chiếu.
    public Page<LotMasterResponse> findLotsByInvHeader(RequestContext context, Long invHeaderId, LotSearch search, Pageable pageable) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);
        return lotMasterRepo.findAllByInvHeader(context.getCompanyId(), invHeader.getId(), search.getCode(),
                search.getItemCode(), search.getFromExpired(), search.getToExpired(), search.getStatus(), pageable);
    }
     */
    public Page<LotMasterResponse> findLotsByInvHeader(RequestContext context, Long invHeaderId, LotSearch search, Pageable pageable) {
        InvHeader invHeader = invHeaderService.findById(context, invHeaderId);
        Set<Long> itemIds = mdCatalog.itemIdsForSqlLike(context, null, search.getItemCode());
        if (itemIds.isEmpty()) return Page.empty(pageable);
        Page<LotMasterResponse> rows = lotMasterRepo.findPageByHeaderAndItemIds(context.getCompanyId(),
                invHeader.getId(), search.getCode(), itemIds, search.getFromExpired(), search.getToExpired(), search.getStatus(), pageable);
        mdCatalog.enrichCatalogRows(context, rows.getContent());
        return rows;
    }

    /**
     * Đếm số lượng lot theo invHeader
     */
    public Long countLotsByInvHeader(RequestContext context, Long invHeaderId) {
        // Validate invHeader tồn tại
        invHeaderService.findById(context, invHeaderId);
        return lotMasterRepo.countByInvHeader(context.getCompanyId(), invHeaderId);
    }

    /**
     * Tính toán số lượng transfer dựa trên type (UNIT hoặc PERCENT)
     */
    private BigDecimal calculateTransferQuantity(LotMaster lot, TransferItem transferItem) {
        BigDecimal available = lot.getOldAvailable();

        // Input Value (Gia tri % hoac Gia tri So luong)
        BigDecimal inputValue = transferItem.getQuantity() != null
                ? transferItem.getQuantity()
                : null;

        // Khong co inputValue => lay available
        if (inputValue == null) {
            return available;
        }

        String type = transferItem.getType() != null ? transferItem.getType().toUpperCase() : "UNIT";

        switch (type) {
            case "UNIT": {
                // UNIT: lay min(inputValue, available)
                return inputValue.min(available);
            }

            case "PERCENT": {
                // PERCENT: inputValue = % (0-100)
                if (inputValue.compareTo(BigDecimal.ZERO) <= 0 || inputValue.compareTo(BigDecimal.valueOf(100)) > 0) {
                    throw new BusinessException(ValidationCode.invalid_request, "Percent must be between 0 and 100");
                }

                // available * inputValue / 100
                BigDecimal percentQty = available
                        .multiply(inputValue)
                        .divide(BigDecimal.valueOf(100), MathContext.DECIMAL128);

                return percentQty.min(available);
            }
            default: {
                // Default to UNIT
                return inputValue.min(available);
            }
        }
    }

    /**
     * Tính toán giá mới khi merge lot theo priceMethod
     *
     * @param sourceLots  List of source lots
     * @param priceMethod Pricing method to use
     * @return Calculated unit cost or null if no change needed
     * @deprecated Use calculateTransferUnitCost instead
     */
    @Deprecated
    protected BigDecimal calculateNewUnitCost(List<LotMaster> sourceLots, String priceMethod) {
        String method = priceMethod == null
                ? ApplicationConstants.PricingMethod.MOVING_AVERAGE.getValue()
                : ApplicationConstants.PricingMethod.canonicalValue(priceMethod);

        Set<BigDecimal> uniqueUnitCosts = sourceLots.stream()
                .map(lot -> Optional.ofNullable(lot.getUnitCost()).orElse(BigDecimal.ZERO))
                .collect(Collectors.toSet());

        if (uniqueUnitCosts.size() == 1) {
            return null;
        }

        if ("TARGET".equals(method)) {
            return null;
        }

        BigDecimal totalWeightedCost = BigDecimal.ZERO;
        BigDecimal totalWeight = BigDecimal.ZERO;
        for (LotMaster lot : sourceLots) {
            BigDecimal weight = Optional.ofNullable(lot.getAvailable()).orElse(BigDecimal.ZERO);
            BigDecimal unitCost = Optional.ofNullable(lot.getUnitCost()).orElse(BigDecimal.ZERO);
            totalWeightedCost = totalWeightedCost.add(unitCost.multiply(weight));
            totalWeight = totalWeight.add(weight);
        }
        return totalWeight.compareTo(BigDecimal.ZERO) > 0
                ? totalWeightedCost.divide(totalWeight, MathContext.DECIMAL64)
                : null;
    }

    /**
     * Tính toán giá mới khi transfer lot theo priceMethod và số lượng transfer thực tế
     */
    private BigDecimal calculateTransferUnitCost(List<LotMaster> sourceLots,
                                                 Map<Long, TransferItem> sourceMapping,
                                                 String priceMethod) {
        String method = priceMethod == null
                ? ApplicationConstants.PricingMethod.MOVING_AVERAGE.getValue()
                : ApplicationConstants.PricingMethod.canonicalValue(priceMethod);

        Set<BigDecimal> uniqueUnitCosts = sourceLots.stream()
                .map(lot -> Optional.ofNullable(lot.getUnitCost()).orElse(BigDecimal.ZERO))
                .collect(Collectors.toSet());

        if (uniqueUnitCosts.size() == 1) {
            return null; // không đổi giá
        }

        if ("TARGET".equals(method)) {
            return null;
        }

        BigDecimal totalWeightedCost = BigDecimal.ZERO;
        BigDecimal totalWeight = BigDecimal.ZERO;
        for (LotMaster lot : sourceLots) {
            TransferItem transferItem = sourceMapping.get(lot.getId());
            BigDecimal weight = Optional.ofNullable(calculateTransferQuantity(lot, transferItem))
                    .orElse(BigDecimal.ZERO);
            BigDecimal unitCost = Optional.ofNullable(lot.getUnitCost()).orElse(BigDecimal.ZERO);
            totalWeightedCost = totalWeightedCost.add(unitCost.multiply(weight));
            totalWeight = totalWeight.add(weight);
        }
        return totalWeight.compareTo(BigDecimal.ZERO) > 0
                ? totalWeightedCost.divide(totalWeight, MathContext.DECIMAL64)
                : null;
    }

    /**
     * Lấy lịch sử đầy đủ của một lot (sử dụng LotHistoryService)
     */
    @Transactional(readOnly = true)
    public Page<LotHistory> getLotFullHistory(RequestContext context, Long lotId, Pageable pageable) {
        LotMaster lotMaster = getLotById(context, lotId);
        return lotHistoryRepo.findByLotCodeOrderByCreateDateDesc(lotMaster.getCode(), pageable);
    }

    /**
     * Điều chỉnh số lượng của lot
     *
     * @param context  RequestContext
     * @param lotId    ID của lot cần điều chỉnh
     * @param quantity Số lượng điều chỉnh (dương = tăng, âm = giảm)
     * @param reason   Lý do điều chỉnh
     */
    @Transactional
    public void adjustLotQuantity(RequestContext context, Long lotId, BigDecimal quantity, String reason) {
        LotMaster lot = getLotById(context, lotId);

        // Sử dụng method tự động tạo lịch sử từ LotMaster
        lot.adjustQuantity(context, quantity, reason);

        // Lưu thay đổi
        lotMasterRepo.save(lot);
    }

    /**
     * Đóng lot (set available = 0 và status = INACTIVE)
     *
     * @param context RequestContext
     * @param lotId   ID của lot cần đóng
     * @param reason  Lý do đóng lot
     */
    @Transactional
    public void closeLot(RequestContext context, Long lotId, String reason) {
        LotMaster lot = getLotById(context, lotId);
        // Sử dụng method tự động tạo lịch sử từ LotMaster
        LotHistory lotDetail = lot.close(context, reason);
        // Lưu thay đổi
        lotMasterRepo.save(lot);
        lotHistoryRepo.save(lotDetail);
    }

    private void validateLotsCompatibility(List<LotMaster> lots) {
        validateLotsCompatibility(lots, null);
    }

    /**
     * Validate tính tương thích của các lot
     *
     * @param lots            Danh sách lot cần validate
     * @param validationRules Quy tắc validation
     */
    private void validateLotsCompatibility(List<LotMaster> lots, LotValidationRules validationRules) {
        if (validationRules == null) {
            validationRules = new LotValidationRules(); // Default rules
        }

        // Validate cùng item
        if (validationRules.isSameItemRequired()) {
            Set<Long> itemIds = lots.stream().map(LotMaster::getItemId).collect(Collectors.toSet());
            if (itemIds.size() > 1) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_same_merge_item);
            }
        }

        // Validate cùng site
        if (validationRules.isSameSiteRequired()) {
            Set<Long> siteIds = lots.stream().map(LotMaster::getSiteId).collect(Collectors.toSet());
            if (siteIds.size() > 1) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_same_merge_site);
            }
        }

        // Validate cùng warehouse
        if (validationRules.isSameWarehouseRequired()) {
            Set<Long> warehouseIds = lots.stream().map(LotMaster::getWarehouseId).collect(Collectors.toSet());
            if (warehouseIds.size() > 1) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_same_merge_warehouse);
            }
        }

        // Validate trạng thái
        if (validationRules.isActiveStatusRequired()) {
            boolean hasInactiveLot = lots.stream().anyMatch(lot -> lot.getStatus().equals(ApplicationConstants.ENTITY_INACTIVE));
            if (hasInactiveLot) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_same_merge_status);
            }
        }
    }

    /**
     * Lấy hoặc tạo lot đích cho transfer
     *
     * @param context  RequestContext
     * @param targetId Thông tin transfer
     * @param sources  Danh sách lot nguồn
     * @return Lot đích
     */
    @Transactional(readOnly = true)
    protected LotMaster getOrCreateTargetLotForTransfer(
            RequestContext context,
            Long targetId,
            List<LotMaster> sources
    ) {
        if (ObjectUtils.isNotEmpty(targetId)) {
            return getLotById(context, targetId);
        } else {
            // Tạo lot mới
            LotMaster lotMaster = sources.getFirst();
            String code = generateCode(context, lotMaster);
            LotMaster targetLot = LotMaster.createLotMaster(context, lotMaster, code);
            targetLot.setInitAvailable(BigDecimal.ZERO);
            targetLot.setQuantity(BigDecimal.ZERO);
            return targetLot;
        }
    }

    /**
     * Lấy toàn bộ lot theo itemId và warehouseId
     *
     * @param context RequestContext
     * @return Danh sách lot
     */
    @Transactional(readOnly = true)
    public List<LotBasicResponse> getLotsByItemIdAndWarehouseId(RequestContext context, LotItemSearch search) {
        try (Stream<LotBasicResponse> rows = lotMasterRepo.streamBasicByCatalogIds(context.getCompanyId(),
                mdCatalog.itemIdsByCodes(context, Set.of(search.getItemCode())),
                mdCatalog.warehouseIdsByCodes(context, Set.of(search.getWarehouseCode())), Set.of(-1L),
                search.getUnit(), ApplicationConstants.ENTITY_ACTIVE)) {
            return rows.toList();
        }
    }

    @Transactional(readOnly = true)
    public List<LotBasicResponse> getLotsByTransaction(
            RequestContext context,
            LotTransactionSearch search
    ) {
        try (Stream<LotBasicResponse> stream =
                     lotMasterRepo.streamBasicByCatalogIds(context.getCompanyId(),
                             mdCatalog.itemIdsByCodes(context, Set.of(search.getItemCode())),
                             "#".equals(search.getWarehouseCode()) ? Set.of(-1L)
                                     : mdCatalog.warehouseIdsByCodes(context, Set.of(search.getWarehouseCode())),
                             mdCatalog.locationIdsByCodes(context, Set.of(search.getLocationCode())),
                             search.getUnit(), ApplicationConstants.ENTITY_ACTIVE)) {
            return stream.toList();
        }
    }

    /**
     * Update ItemWarehouse allocated quantity
     * Ensures the quantity is converted to the appropriate unit for the ItemWarehouse
     */
    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
    private void updateItemWarehouseAllocated(RequestContext context, LotPickRequest request, BigDecimal quantity, boolean isAdd) {
        if (quantity == null || quantity.abs().compareTo(ApplicationConstants.EPSILON) < 0) {
            return;
        }

        try {
            // Get item information to determine base unit
            Optional<ItemDTO> itemResponseOpt = mdItemExchangeService.loadMdItemWithExchanges(context, request.getItemCode());
            if (itemResponseOpt.isEmpty()) {
                log.warn("Item not found for warehouse allocation update: {}", request.getItemCode());
                return;
            }

            ItemDTO itemResponse = itemResponseOpt.get();
            String baseUnit = itemResponse.getUnit();
            String requestUnit = request.getUnit();

            // Determine which unit to use for ItemWarehouse lookup
            String warehouseUnit = baseUnit;
            BigDecimal adjustedQuantity = quantity;

            // Convert quantity if needed
            if (!Objects.equals(requestUnit, baseUnit)) {
                log.debug("Converting quantity {} from {} to base unit {} for item {}",
                        quantity, requestUnit, baseUnit, request.getItemCode());

                adjustedQuantity = mdItemExchangeService.convertQuantity(
                        context, request.getItemCode(), requestUnit, baseUnit, quantity, itemResponse);
                log.debug("Converted quantity: {} {} = {} {}",
                        quantity, requestUnit, adjustedQuantity, baseUnit);
            }

            // Find ItemWarehouse record with the appropriate unit
            Optional<ItemWarehouse> itemWarehouseOpt = itemWarehouseRepo.findByCompanyIdAndSiteCodeAndWarehouseCodeAndItemCodeAndUnit(
                    context.getCompanyId(), request.getSiteCode(), request.getWarehouseCode(),
                    request.getItemCode(), warehouseUnit);

            if (itemWarehouseOpt.isPresent()) {
                ItemWarehouse itemWarehouse = itemWarehouseOpt.get();

                BigDecimal currentAllocated = Optional.ofNullable(itemWarehouse.getAllocated())
                        .orElse(BigDecimal.ZERO);

                BigDecimal qty = Optional.of(adjustedQuantity)
                        .orElse(BigDecimal.ZERO);

                BigDecimal newAllocated = isAdd
                        ? currentAllocated.add(qty)
                        : currentAllocated.subtract(qty);

                // Ensure allocated doesn't go below 0
                if (newAllocated.compareTo(BigDecimal.ZERO) < 0) {
                    newAllocated = BigDecimal.ZERO;
                }

                itemWarehouse.setAllocated(newAllocated);
                itemWarehouse.setUpdateBy(context.getRequester());
                itemWarehouse.setModifiedDate(context.getRequestTime());

                // Recalculate available = onHand - allocated
                BigDecimal onHand = Optional.ofNullable(itemWarehouse.getOnHand())
                        .orElse(BigDecimal.ZERO);

                itemWarehouse.setAvailable(onHand.subtract(newAllocated));

                itemWarehouseRepo.save(itemWarehouse);

                log.debug("Updated ItemWarehouse allocated for item {} in unit {}: {} {} (was: {}, now: {})",
                        request.getItemCode(), warehouseUnit, isAdd ? "added" : "subtracted",
                        qty, currentAllocated, newAllocated);
            } else {
                log.warn("ItemWarehouse not found for allocated update: companyId={}, siteId={}, warehouseId={}, itemId={}, unit={}",
                        context.getCompanyId(), request.getSiteCode(), request.getWarehouseCode(), request.getItemCode(), warehouseUnit);
            }
        } catch (Exception e) {
            log.error("Error updating ItemWarehouse allocated quantity: {}", e.getMessage(), e);
        }
    }
     */


    /**
     * Phê duyệt PICK - trừ thực tế số lượng lot
     *
     * @param context     RequestContext
     * @param invHeaderId ID của invHeader
     * @return Kết quả phê duyệt
     */
    @Transactional
    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
    public Map<String, Object> approveLotPick(RequestContext context, Long invHeaderId) {
        // Lấy tất cả LotAction đã reserve cho invHeader này
        List<LotTransaction> reservedActions = lotTransactionRepo.findByInvHeaderAndPickStatus(
                context.getCompanyId(), invHeaderId, ApplicationConstants.STATUS_NEW);

        if (reservedActions.isEmpty()) {
            throw new BusinessException(ValidationCode.lot_not_found);
        }

        List<LotHistory> lotHistories = new ArrayList<>();
        List<LotTransaction> updatedActions = new ArrayList<>();

        // Group by item/warehouse/site/unit for ItemWarehouse updates
        Map<String, BigDecimal> allocatedReductions = new HashMap<>();

        for (LotTransaction action : reservedActions) {
            // Phê duyệt action
            action.approve();
            updatedActions.add(action);

            // Trừ thực tế số lượng lot
            LotMaster lot = getLotById(context, action.getLotId());
            LotActionInfo lotActionInfo = LotActionInfo.createPick(ApplicationConstants.Command.DECREASE);

            LotHistory history = lot.split(context, action.getQuantity(), lotActionInfo, lot);
            lotHistories.add(history);

            // Track allocated quantity reduction for ItemWarehouse update
            String key = action.getItemId() + ":" + action.getWarehouseId() + ":" + action.getSiteId() + ":" + action.getUnit();
            allocatedReductions.merge(key, action.getQuantity(), BigDecimal::add);
        }

        // Lưu tất cả thay đổi
        lotTransactionRepo.saveAll(updatedActions);
        if (ObjectUtils.isNotEmpty(lotHistories)) {
            lotHistoryRepo.saveAll(lotHistories);
        }

        // Update ItemWarehouse allocated quantities (subtract allocated since we're executing the pick)
        for (Map.Entry<String, BigDecimal> entry : allocatedReductions.entrySet()) {
            String[] parts = entry.getKey().split(":");
            String itemCode = parts[0];
            String warehouseCode = parts[1];
            String siteCode = parts[2];
            String unit = parts[3];
            BigDecimal quantity = entry.getValue();

            LotPickRequest tempRequest = LotPickRequest.builder()
                    .itemCode(itemCode)
                    .warehouseCode(warehouseCode)
                    .siteCode(siteCode)
                    .unit(unit)
                    .build();

            log.debug("Approving pick: Updating warehouse allocation for item={}, warehouse={}, unit={}, quantity={}",
                    itemCode, warehouseCode, unit, quantity);

            // The updateItemWarehouseAllocated method will handle unit conversion
            updateItemWarehouseAllocated(context, tempRequest, quantity, false);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("approvedCount", updatedActions.size());
        result.put("totalQuantity", updatedActions.stream()
                .map(tx -> Optional.ofNullable(tx.getQuantity()).orElse(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add));

        return result;
    }
     */
    public Map<String, Object> approveLotPick(RequestContext context, Long invHeaderId) {
        // Lấy tất cả LotAction đã reserve cho invHeader này
        List<LotTransaction> reservedActions = lotTransactionRepo.findByInvHeaderAndPickStatus(
                context.getCompanyId(), invHeaderId, ApplicationConstants.STATUS_NEW);

        if (reservedActions.isEmpty()) {
            throw new BusinessException(ValidationCode.lot_not_found);
        }

        List<LotHistory> lotHistories = new ArrayList<>();
        List<LotTransaction> updatedActions = new ArrayList<>();

        // Group by item/warehouse/site/unit for ItemWarehouse updates

        for (LotTransaction action : reservedActions) {
            // Phê duyệt action
            action.approve();
            updatedActions.add(action);

            // Trừ thực tế số lượng lot
            LotMaster lot = getLotById(context, action.getLotId());
            LotActionInfo lotActionInfo = LotActionInfo.createPick(ApplicationConstants.Command.DECREASE);

            LotHistory history = lot.split(context, action.getQuantity(), lotActionInfo, lot);
            lotHistories.add(history);

            // Track allocated quantity reduction for ItemWarehouse update
        }

        // Lưu tất cả thay đổi
        lotTransactionRepo.saveAll(updatedActions);
        if (ObjectUtils.isNotEmpty(lotHistories)) {
            lotHistoryRepo.saveAll(lotHistories);
        }

        releasePickAllocations(context, reservedActions);

        Map<String, Object> result = new HashMap<>();
        result.put("approvedCount", updatedActions.size());
        result.put("totalQuantity", updatedActions.stream()
                .map(tx -> Optional.ofNullable(tx.getQuantity()).orElse(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add));

        return result;
    }

    /**
     * Hủy PICK - giải phóng lot đã reserve
     *
     * @param context     RequestContext
     * @param invHeaderId ID của invHeader
     * @param reason      Lý do hủy
     * @return Kết quả hủy
     */
    @Transactional
    /** Giai đoạn 2: hàm cũ dùng danh mục Kho, giữ để đối chiếu.
    public Map<String, Object> cancelLotPick(RequestContext context, Long invHeaderId, String reason) {
        // Lấy tất cả LotAction đã reserve cho invHeader này
        List<LotTransaction> reservedActions = lotTransactionRepo.findByInvHeaderAndPickStatus(
                context.getCompanyId(), invHeaderId, ApplicationConstants.STATUS_NEW);

        if (reservedActions.isEmpty()) {
            throw new BusinessException(ValidationCode.lot_not_found);
        }

        // Group by item/warehouse/site/unit for ItemWarehouse updates
        Map<String, BigDecimal> allocatedReductions = new HashMap<>();

        // Cập nhật trạng thái thành CANCELLED
        for (LotTransaction action : reservedActions) {
            action.updateStatus(ApplicationConstants.STATUS_CANCELLED, reason);

            // Track allocated quantity reduction for ItemWarehouse update
            String key = action.getItemId() + ":" + action.getWarehouseId() + ":" + action.getSiteId() + ":" + action.getUnit();
            allocatedReductions.merge(key, action.getQuantity(), BigDecimal::add);
        }

        lotTransactionRepo.saveAll(reservedActions);

        // Update ItemWarehouse allocated quantities (subtract allocated since we're cancelling)
        for (Map.Entry<String, BigDecimal> entry : allocatedReductions.entrySet()) {
            String[] parts = entry.getKey().split(":");
            String itemCode = parts[0];
            String warehouseCode = parts[1];
            String siteCode = parts[2];
            String unit = parts[3];
            BigDecimal quantity = entry.getValue();

            LotPickRequest tempRequest = LotPickRequest.builder()
                    .itemCode(itemCode)
                    .warehouseCode(warehouseCode)
                    .siteCode(siteCode)
                    .unit(unit)
                    .build();

            log.debug("Cancelling pick: Updating warehouse allocation for item={}, warehouse={}, unit={}, quantity={}",
                    itemCode, warehouseCode, unit, quantity);

            // The updateItemWarehouseAllocated method will handle unit conversion
            updateItemWarehouseAllocated(context, tempRequest, quantity, false);
        }

        Map<String, Object> result = new HashMap<>();
        result.put("cancelledCount", reservedActions.size());
        result.put("totalQuantity", reservedActions.stream()
                .map(tx -> Optional.ofNullable(tx.getQuantity()).orElse(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add));

        return result;
    }
     */
    public Map<String, Object> cancelLotPick(RequestContext context, Long invHeaderId, String reason) {
        // Lấy tất cả LotAction đã reserve cho invHeader này
        List<LotTransaction> reservedActions = lotTransactionRepo.findByInvHeaderAndPickStatus(
                context.getCompanyId(), invHeaderId, ApplicationConstants.STATUS_NEW);

        if (reservedActions.isEmpty()) {
            throw new BusinessException(ValidationCode.lot_not_found);
        }

        // Group by item/warehouse/site/unit for ItemWarehouse updates

        // Cập nhật trạng thái thành CANCELLED
        for (LotTransaction action : reservedActions) {
            action.updateStatus(ApplicationConstants.STATUS_CANCELLED, reason);

            // Track allocated quantity reduction for ItemWarehouse update
        }

        lotTransactionRepo.saveAll(reservedActions);

        releasePickAllocations(context, reservedActions);

        Map<String, Object> result = new HashMap<>();
        result.put("cancelledCount", reservedActions.size());
        result.put("totalQuantity", reservedActions.stream()
                .map(tx -> Optional.ofNullable(tx.getQuantity()).orElse(BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add));

        return result;
    }

    /**
     * Xử lý PICK hết hạn - tự động hủy các PICK đã hết hạn
     *
     * @param context RequestContext
     * @return Kết quả xử lý
     */
    @Transactional
    public Map<String, Object> processExpiredPicks(RequestContext context) {
        List<LotTransaction> expiredActions = lotTransactionRepo.findExpiredReservedActions(
                context.getCompanyId(), Instant.now());

        if (expiredActions.isEmpty()) {
            return Map.of("processedCount", 0, "message", "Không có PICK nào hết hạn");
        }

        // Cập nhật trạng thái thành EXPIRED
        for (LotTransaction action : expiredActions) {
            action.updateStatus(ApplicationConstants.STATUS_EXPIRED, "Tự động hủy do hết hạn");
        }

        lotTransactionRepo.saveAll(expiredActions);

        Map<String, Object> result = new HashMap<>();
        result.put("processedCount", expiredActions.size());
        result.put("totalQuantity", expiredActions.stream()
                .map(LotTransaction::getQuantity)
                .reduce(BigDecimal.ZERO, BigDecimal::add));

        return result;
    }

    public void processUpdateLotForInvoice(
            RequestContext context,
            InvTransactionDTO invTransaction,
            String baseUnit,
            BigDecimal baseQuantity,
            InvHeaderDTO invHeader,
            Map<Long, LotMasterDTO> lotMasterDTOByMap,
            Map<Long, LotTransactionDTO> lotTransactionDTOByMap
    ) {
        invTransaction.setHeaderId(invHeader.getId());
        invTransaction.setHeaderCode(invHeader.getCode());
        invTransaction.setUnitBase(baseUnit);

        BigDecimal remainQuantity = baseQuantity;

        if (ObjectUtils.isEmpty(lotMasterDTOByMap)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_found);
        }

        Long lotLookupId = invTransaction.getLotId() != null
                ? invTransaction.getLotId() : invTransaction.getRefId();
        LotMasterDTO lotMasterDTO = lotMasterDTOByMap.get(lotLookupId);
        if (ObjectUtils.isEmpty(lotMasterDTO)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_found);
        }

        BigDecimal currentAvailable = Optional.ofNullable(lotMasterDTO.getAvailable()).orElse(BigDecimal.ZERO);
        if (currentAvailable.compareTo(BigDecimal.ZERO) <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity);
        }

        BigDecimal deduct = currentAvailable.min(remainQuantity);

        BigDecimal currentUnitCost = lotMasterDTO.getUnitCost();

        // Cập nhật lot
        BigDecimal newAvailable = currentAvailable.subtract(deduct);
        lotMasterDTO.setAvailable(newAvailable);

        // Gia tri dieu chinh duoc nhan tu Invoice
        BigDecimal adjustDiffAmount = invTransaction.getAdjustDiffAmount();
        if (ObjectUtils.isEmpty(adjustDiffAmount)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.transaction_validate_not_found_unit_cost_adjust);
        }

        // So luong dau vao
        BigDecimal inputQuantity = Optional.ofNullable(invTransaction.getQuantity()).orElse(BigDecimal.ZERO);

        // Gia tri dieu chinh tu so luong
        BigDecimal adjustedValue = inputQuantity.multiply(currentUnitCost);

        // Gia tri chenh lech
        BigDecimal differentialValue = adjustedValue.add(adjustDiffAmount);

        // Don gia dieu chinh = ((Don gia Lo * So luong Lo) + Gia tri chenh lech) / So luong Lo
        BigDecimal adjustUnitCost =
                currentUnitCost
                        .multiply(currentAvailable)
                        .add(differentialValue)
                        .divide(currentAvailable, MathContext.DECIMAL128);

        // Don gia dieu chinh mang cot nay di tinh toan
        invTransaction.setUnitCost(adjustUnitCost);
        invTransaction.setTotalAmount(differentialValue);

        // Gan lai don gia cua Lo
        lotMasterDTO.setUnitCost(adjustUnitCost);

        remainQuantity = remainQuantity.subtract(deduct);

        LotTransactionDTO lotTransactionDTO = LotTransactionDTO.create(
                context, invHeader.getId(), invHeader.getTransCode(), invHeader.getTransaction(),
                invTransaction, lotMasterDTO, deduct
        );
        lotTransactionDTO.setUnitBase(baseUnit);
        lotTransactionDTO.setTotalAmount(invTransaction.getTotalAmount()); // Mang di dieu chinh
        lotTransactionDTOByMap.put(lotTransactionDTO.getId(), lotTransactionDTO);

        invTransaction.setLotId(lotMasterDTO.getId());

        if (remainQuantity.compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity);
        }
    }

    public void processUpdateLot(
            RequestContext context,
            boolean isCompany,
            InvTransactionDTO invTransaction,
            String pricingMethod,
            String baseUnit,
            BigDecimal baseQuantity,
            InvHeaderDTO invHeader,
            List<LotMasterDTO> lotMasterDTOs,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            Map<Long, LotTransactionDTO> lotTransactionDTOByMap
    ) {
        invTransaction.setHeaderId(invHeader.getId());
        invTransaction.setHeaderCode(invHeader.getCode());
        invTransaction.setUnitBase(baseUnit);

        BigDecimal remainQuantity = Optional.ofNullable(baseQuantity).orElse(BigDecimal.ZERO);

        if (ApplicationConstants.PricingMethod.isSpecificLotSelection(pricingMethod)
                && invTransaction.getLotId() == null
                && ObjectUtils.isEmpty(invTransaction.getLotCode())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_found);
        }

        boolean useOriginalLotCost = usesOriginalLotCost(invHeader.getTransType());
        // Chỉ LOT mới bị khóa vào lô người dùng chọn. FIFO/LIFO/FEFO phải được phép
        // phân bổ tiếp qua nhiều lô theo đúng thứ tự khi lô đầu không đủ số lượng.
        boolean explicitlySelectedLot = restrictToSelectedLot(pricingMethod);

        List<LotMasterDTO> matchingLots = lotMasterDTOs.stream()
                .filter(lot -> Optional.ofNullable(lot.getQuantity()).orElse(BigDecimal.ZERO)
                        .compareTo(BigDecimal.ZERO) > 0
                        && (!explicitlySelectedLot || matchesSelectedLot(lot, invTransaction))
                        && matchesStorage(lot, invTransaction))
                .toList();
        Instant businessTime = effectiveBusinessTime(invHeader.getTransDate(), context);
        List<LotMasterDTO> lotMasterDTOsBy = matchingLots.stream()
                .filter(lot -> !requiresUnexpiredLot(invHeader.getTransaction())
                        || isNotExpired(lot.getExpiredDate(), businessTime))
                .sorted(issueComparator(pricingMethod))
                .toList();

        if (ObjectUtils.isEmpty(lotMasterDTOsBy)) {
            if (!matchingLots.isEmpty()) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.lot_master_expired_not_allowed);
            }
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_found);
        }

        BigDecimal totalAmount = BigDecimal.ZERO;
        BigDecimal totalInventoryAmount = BigDecimal.ZERO;
        BigDecimal totalStandardAmount = BigDecimal.ZERO;
        BigDecimal selectedQuantity = BigDecimal.ZERO;
        Set<Long> selectedLotIds = new LinkedHashSet<>();

        for (LotMasterDTO lot : lotMasterDTOsBy) {
            if (remainQuantity.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }

            BigDecimal itemPrice = resolveIssueCost(
                    invTransaction,
                    lot,
                    pricingMethod,
                    getPriceCommon(isCompany, lot, pricingMethod, itemSiteDTOByMap,
                            useOriginalLotCost, invTransaction.getStandardCost()));

            BigDecimal currentAvailable = Optional.ofNullable(lot.getAvailable())
                    .orElse(BigDecimal.ZERO);

            lot.setAvailable(currentAvailable);

            if (currentAvailable.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            BigDecimal deduct = currentAvailable.min(remainQuantity);
            if (deduct.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            BigDecimal newAvailable = currentAvailable.subtract(deduct);
            lot.setAvailable(newAvailable);

            remainQuantity = remainQuantity.subtract(deduct);

            LotTransactionDTO lotTransactionDTO = LotTransactionDTO.create(
                    context,
                    invHeader.getId(),
                    invHeader.getTransCode(),
                    invHeader.getTransaction(),
                    invTransaction,
                    lot,
                    deduct
            );
            lotTransactionDTO.setUnitCost(itemPrice);
            lotTransactionDTO.setUnitCostAtTime(
                    Optional.ofNullable(lot.getUnitCost()).orElse(BigDecimal.ZERO));
            BigDecimal layerStandardCost = ApplicationConstants.PricingMethod.isStandardCost(pricingMethod)
                    ? getStandardCostSnapshot(context, lot.getId(), invTransaction.getStandardCost())
                    : invTransaction.getStandardCost();
            lotTransactionDTO.setStandardCost(layerStandardCost);
            lotTransactionDTO.updateTotalAmount();

            log.debug("---> [LotService] lotTransaction created: id={} lotId={} itemId={} siteId={} unit='{}' unitBase='{}' qty={}",
                    lotTransactionDTO.getId(), lotTransactionDTO.getLotId(),
                    lotTransactionDTO.getItemId(), lotTransactionDTO.getSiteId(),
                    lotTransactionDTO.getUnit(), baseUnit, deduct);

            if (lotTransactionDTO.getUnit() != null) {
                lotTransactionDTO.setUnit(lotTransactionDTO.getUnit().trim());
            }
            lotTransactionDTO.setUnitBase(baseUnit != null ? baseUnit.trim() : null);
            lotTransactionDTOByMap.put(lotTransactionDTO.getId(), lotTransactionDTO);

            selectedLotIds.add(lot.getId());
            totalAmount = totalAmount.add(itemPrice.multiply(deduct));
            totalInventoryAmount = totalInventoryAmount.add(
                    Optional.ofNullable(lot.getUnitCost()).orElse(BigDecimal.ZERO).multiply(deduct));
            selectedQuantity = selectedQuantity.add(deduct);
            if (ApplicationConstants.PricingMethod.isStandardCost(pricingMethod)) {
                totalStandardAmount = totalStandardAmount.add(
                        CalculationBusiness.requireStandardCost(layerStandardCost).multiply(deduct));
            }
        }

        invTransaction.setLotId(selectedLotIds.size() == 1 ? selectedLotIds.iterator().next() : null);
        invTransaction.setTotalAmount(totalAmount);
        updateManualSpecificCostRollup(
                invTransaction, pricingMethod, totalAmount, totalInventoryAmount, selectedQuantity);
        if (ApplicationConstants.PricingMethod.isStandardCost(pricingMethod)
                && selectedQuantity.compareTo(BigDecimal.ZERO) > 0) {
            invTransaction.setStandardCost(totalStandardAmount.divide(selectedQuantity, MathContext.DECIMAL128));
        }

        if (remainQuantity.compareTo(BigDecimal.ZERO) > 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity);
        }
    }

    public BigDecimal processUpdateLot(
            RequestContext context,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            InvTransactionDTO invTransactionDTO,
            String pricingMethod,
            BigDecimal baseQuantity,
            InvHeader invHeader,
            RefTransactionResponse refResponse
    ) {
        return baseProcessUpdateLot(
                context, showError, infoMessages, invTransactionDTO, pricingMethod,
                baseQuantity, invHeader.getId(), invHeader.getTransCode(), invHeader.getTransaction(),
                invHeader.getTransType(), invHeader.getTransDate(), refResponse
        );
    }

    public BigDecimal processUpdateLot(
            RequestContext context,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            InvTransactionDTO invTransactionDTO,
            String pricingMethod,
            BigDecimal baseQuantity,
            InvHeaderDTO invHeader,
            RefTransactionResponse refResponse
    ) {
        return baseProcessUpdateLot(
                context, showError, infoMessages, invTransactionDTO, pricingMethod,
                baseQuantity, invHeader.getId(), invHeader.getTransCode(), invHeader.getTransaction(),
                invHeader.getTransType(), invHeader.getTransDate(), refResponse
        );
    }

    public BigDecimal baseProcessUpdateLot(
            RequestContext context,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            InvTransactionDTO invTransactionDTO,
            String pricingMethod,
            BigDecimal baseQuantity,
            Long headerId,
            String transCode,
            String transaction,
            String transType,
            Instant transDate,
            RefTransactionResponse refResponse
    ) {
        BigDecimal remainQuantity = Optional.ofNullable(baseQuantity).orElse(BigDecimal.ZERO);

        List<LotMasterDTO> matchingLots = refResponse.getLotMasterDTOs().stream()
                .filter(lot -> Optional.ofNullable(lot.getQuantity()).orElse(BigDecimal.ZERO)
                        .compareTo(BigDecimal.ZERO) > 0
                        && matchesStorage(lot, invTransactionDTO))
                .toList();
        Instant businessTime = effectiveBusinessTime(transDate, context);
        List<LotMasterDTO> lotMasterDTOsBy = matchingLots.stream()
                .filter(lot -> !requiresUnexpiredLot(transaction)
                        || isNotExpired(lot.getExpiredDate(), businessTime))
                .sorted(issueComparator(pricingMethod))
                .toList();

        if (ObjectUtils.isEmpty(lotMasterDTOsBy)) {
            handleInfoMessages(
                    showError, infoMessages, invTransactionDTO.getCheckId(), "lotMasters",
                    matchingLots.isEmpty()
                            ? ValidationCode.lot_master_validate_not_found
                            : ValidationCode.lot_master_expired_not_allowed
            );
            return BigDecimal.valueOf(-1);
        }

        BigDecimal totalAmount = BigDecimal.ZERO;
        BigDecimal totalInventoryAmount = BigDecimal.ZERO;
        BigDecimal totalStandardAmount = BigDecimal.ZERO;
        BigDecimal selectedQuantity = BigDecimal.ZERO;
        Set<Long> selectedLotIds = new LinkedHashSet<>();
        String selectedLotCode = null;
        // Ap gia = 0 cho trung binh thang
        boolean isAveragePeriod = ApplicationConstants.PricingMethod.AVERAGE_PERIOD.getValue()
                .equals(invTransactionDTO.getPricingMethod())
                && "GI".equals(transaction);

        for (LotMasterDTO lot : lotMasterDTOsBy) {
            if (remainQuantity.compareTo(BigDecimal.ZERO) <= 0) {
                break;
            }

            BigDecimal itemPrice = isAveragePeriod ? BigDecimal.ZERO : resolveIssueCost(
                    invTransactionDTO,
                    lot,
                    pricingMethod,
                    getPriceCommon(
                            refResponse.isCompany(), lot, pricingMethod,
                            refResponse.getItemSiteDTOMap(), usesOriginalLotCost(transType),
                            invTransactionDTO.getStandardCost()
                    ));

            BigDecimal currentAvailable = Optional.ofNullable(lot.getAvailable())
                    .orElse(BigDecimal.ZERO);

            lot.setAvailable(currentAvailable);

            if (currentAvailable.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            BigDecimal deduct = currentAvailable.min(remainQuantity);
            if (deduct.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            BigDecimal newAvailable = currentAvailable.subtract(deduct);
            lot.setAvailable(newAvailable);

            remainQuantity = remainQuantity.subtract(deduct);

            LotTransactionDTO lotTransactionDTO = LotTransactionDTO.create(
                    context, headerId, transCode, transaction, invTransactionDTO, lot, deduct
            );
            lotTransactionDTO.setUnitCost(itemPrice);
            lotTransactionDTO.setUnitCostAtTime(
                    Optional.ofNullable(lot.getUnitCost()).orElse(BigDecimal.ZERO));
            BigDecimal layerStandardCost = ApplicationConstants.PricingMethod.isStandardCost(pricingMethod)
                    ? getStandardCostSnapshot(context, lot.getId(), invTransactionDTO.getStandardCost())
                    : invTransactionDTO.getStandardCost();
            lotTransactionDTO.setStandardCost(layerStandardCost);
            lotTransactionDTO.updateTotalAmount();

            refResponse.getLotTransactionDTOMap().put(lotTransactionDTO.getId(), lotTransactionDTO);

            selectedLotIds.add(lot.getId());
            selectedLotCode = lot.getCode();
            totalAmount = totalAmount.add(itemPrice.multiply(deduct));
            totalInventoryAmount = totalInventoryAmount.add(
                    Optional.ofNullable(lot.getUnitCost()).orElse(BigDecimal.ZERO).multiply(deduct));
            selectedQuantity = selectedQuantity.add(deduct);
            if (ApplicationConstants.PricingMethod.isStandardCost(pricingMethod)) {
                totalStandardAmount = totalStandardAmount.add(
                        CalculationBusiness.requireStandardCost(layerStandardCost).multiply(deduct));
            }
        }

        invTransactionDTO.setLotId(selectedLotIds.size() == 1 ? selectedLotIds.iterator().next() : null);
        invTransactionDTO.setLotCode(selectedLotIds.size() == 1 ? selectedLotCode : null);
        invTransactionDTO.setTotalAmount(totalAmount);
        updateManualSpecificCostRollup(
                invTransactionDTO, pricingMethod, totalAmount, totalInventoryAmount, selectedQuantity);
        if (ApplicationConstants.PricingMethod.isStandardCost(pricingMethod)
                && selectedQuantity.compareTo(BigDecimal.ZERO) > 0) {
            invTransactionDTO.setStandardCost(
                    totalStandardAmount.divide(selectedQuantity, MathContext.DECIMAL128));
        }

        return remainQuantity;
    }

    public void processUpdateLot(
            RequestContext context,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            BigDecimal baseQuantity,
            String baseUnit,
            InvHeader invHeader,
            InvTransactionDTO invTransactionDTO,
            List<LotMasterDTO> inputLotMasterDTOs,
            RefTransactionResponse refResponse
    ) {
        baseProcessUpdateLot(
                context, showError, infoMessages, baseQuantity, baseUnit,
                invHeader.getId(), invHeader.getTransCode(), invHeader.getTransaction(),
                invHeader.getTransDate(), invTransactionDTO, inputLotMasterDTOs, refResponse
        );
    }

    public void processUpdateLot(
            RequestContext context,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            BigDecimal baseQuantity,
            String baseUnit,
            InvHeaderDTO invHeader,
            InvTransactionDTO invTransactionDTO,
            List<LotMasterDTO> inputLotMasterDTOs,
            RefTransactionResponse refResponse
    ) {
        baseProcessUpdateLot(
                context, showError, infoMessages, baseQuantity, baseUnit,
                invHeader.getId(), invHeader.getTransCode(), invHeader.getTransaction(),
                invHeader.getTransDate(), invTransactionDTO, inputLotMasterDTOs, refResponse
        );
    }

    public void baseProcessUpdateLot(
            RequestContext context,
            boolean showError,
            Map<Long, List<InfoMessageDTO>> infoMessages,
            BigDecimal baseQuantity,
            String baseUnit,
            Long headerId,
            String transCode,
            String transaction,
            Instant transDate,
            InvTransactionDTO invTransactionDTO,
            List<LotMasterDTO> inputLotMasterDTOs,
            RefTransactionResponse refResponse
    ) {
        Long checkId = invTransactionDTO.getCheckId();

        if (ObjectUtils.isEmpty(inputLotMasterDTOs)) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "lotMasters",
                    ValidationCode.lot_master_validate_required_data_lot
            );
            return;
        }

        BigDecimal totalAmount = BigDecimal.ZERO;
        BigDecimal totalInventoryAmount = BigDecimal.ZERO;
        BigDecimal totalBaseQuantity = BigDecimal.ZERO;
        BigDecimal baseQty = Optional.ofNullable(baseQuantity).orElse(BigDecimal.ZERO);

        for (LotMasterDTO lotMasterDTO : inputLotMasterDTOs) {
            BigDecimal inputQuantity = Optional.ofNullable(lotMasterDTO.getQuantity())
                    .orElse(BigDecimal.ZERO);
            if (inputQuantity.signum() < 0) {
                handleInfoMessages(showError, infoMessages, checkId, "lotMasters",
                        ValidationCode.lot_transaction_validate_quantity_invalid);
                continue;
            }
            // Lô 0 của GI không có movement; ADJ-IN/ADJ-OUT vẫn cần dòng 0 để điều chỉnh giá trị.
            if (inputQuantity.signum() == 0
                    && ApplicationConstants.AdjustmentType.fromCode(transaction).isEmpty()) {
                continue;
            }
            LotMasterDTO currentDTO = refResponse.getLotMasterDTOs().stream()
                    // LOT là xuất đích danh: ưu tiên khóa chính đã chọn; chỉ fallback code
                    // để tương thích payload cũ chưa truyền lot_id.
                    .filter(lot -> matchesInputLot(lot, lotMasterDTO))
                    .filter(lot -> matchesStorage(lot, invTransactionDTO))
                    .findFirst()
                    .orElse(null);

            if (ObjectUtils.isEmpty(currentDTO)) {
                handleInfoMessages(
                        showError, infoMessages, checkId, "lotMasters",
                        ValidationCode.lot_master_validate_not_found
                );
                continue;
            }

            if (requiresUnexpiredLot(transaction)
                    && !isNotExpired(currentDTO.getExpiredDate(),
                    effectiveBusinessTime(transDate, context))) {
                handleInfoMessages(
                        showError, infoMessages, checkId, "lotMasters",
                        ValidationCode.lot_master_expired_not_allowed
                );
                continue;
            }

            BigDecimal currentAvailable = Optional.ofNullable(currentDTO.getAvailable())
                    .orElse(BigDecimal.ZERO);

            if (currentAvailable.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            BigDecimal convertQuantity = mdItemExchangeService.convertQuantity(
                    context,
                    currentDTO.getItemCode(),
                    currentDTO.getUnit(),
                    baseUnit,
                    inputQuantity,
                    refResponse.getItemDTOMap().get(currentDTO.getItemCode())
            );

            BigDecimal lotUnitCost = Optional.ofNullable(currentDTO.getUnitCost())
                    .orElse(BigDecimal.ZERO);

            // Ap gia = 0 cho trung binh thang
            boolean isAveragePeriod = ApplicationConstants.PricingMethod.AVERAGE_PERIOD.getValue()
                            .equals(invTransactionDTO.getPricingMethod())
                    && "GI".equals(transaction);

            BigDecimal issueUnitCost = isAveragePeriod
                    ? BigDecimal.ZERO
                    : resolveSelectedLotIssueCost(
                    invTransactionDTO.getPricingMethod(),
                    lotMasterDTO.getUnitCost(),
                    lotUnitCost
            );

            totalBaseQuantity = totalBaseQuantity.add(convertQuantity);

            if (totalBaseQuantity.compareTo(baseQty) > 0) {
                handleInfoMessages(
                        showError, infoMessages, checkId, "lotMasters",
                        ValidationCode.transaction_validate_check_value_total_quantity_gi_lot_exceed
                );
                continue;
            }

            Optional<ApplicationConstants.AdjustmentType> optAdjustType =
                    ApplicationConstants.AdjustmentType.fromCode(transaction);

            boolean increase = optAdjustType
                    .map(type -> type == ApplicationConstants.AdjustmentType.ADJ_IN)
                    .orElse(false);

            BigDecimal adjustmentFactor = increase
                    ? BigDecimal.ONE
                    : BigDecimal.ONE.negate();

            if (ObjectUtils.isEmpty(currentDTO.getOldAvailable())) {
                currentDTO.setOldAvailable(currentAvailable);
            }

            BigDecimal newAvailable = currentAvailable.add(inputQuantity.multiply(adjustmentFactor));
            currentDTO.setAvailable(newAvailable);

            if (newAvailable.compareTo(BigDecimal.ZERO) < 0) {
                handleInfoMessages(
                        showError, infoMessages, checkId, "lotMasters",
                        ValidationCode.transaction_validate_check_value_lot_quantity_negative
                );
                continue;
            }

            LotTransactionDTO lotTransactionDTO = LotTransactionDTO.create(
                    context,
                    headerId,
                    transCode,
                    transaction,
                    invTransactionDTO,
                    currentDTO,
                    inputQuantity
            );
            lotTransactionDTO.setUnitCost(issueUnitCost);
            lotTransactionDTO.setUnitCostAtTime(lotUnitCost);
            lotTransactionDTO.updateTotalAmount();

            refResponse.getLotTransactionDTOMap().put(lotTransactionDTO.getId(), lotTransactionDTO);

            invTransactionDTO.setLotId(currentDTO.getId());
            invTransactionDTO.setLotCode(currentDTO.getCode());

            totalAmount = totalAmount.add(issueUnitCost.multiply(convertQuantity));
            totalInventoryAmount = totalInventoryAmount.add(lotUnitCost.multiply(convertQuantity));
        }

        // Tổng các lot_transaction phải phủ đúng số lượng của inv_transaction.
        // Nếu thiếu, lúc phê duyệt tuyệt đối không được tự tìm thêm lô theo FIFO.
        if (isSelectedLotQuantityInsufficient(totalBaseQuantity, baseQty)) {
            handleInfoMessages(
                    showError, infoMessages, checkId, "lotMasters",
                    ValidationCode.lot_master_validate_not_enough_quantity
            );
        }

        invTransactionDTO.setTotalAmount(totalAmount);
        updateManualSpecificCostRollup(
                invTransactionDTO, invTransactionDTO.getPricingMethod(), totalAmount,
                totalInventoryAmount, totalBaseQuantity);

    }

    static boolean matchesInputLot(LotMasterDTO current, LotMasterDTO selected) {
        if (current == null || selected == null) {
            return false;
        }
        if (selected.getId() != null) {
            return Objects.equals(current.getId(), selected.getId());
        }
        return ObjectUtils.isNotEmpty(selected
                .getCode())
                && StringUtils.equalsIgnoreCase(current.getCode(), selected.getCode());
    }

    static boolean isSelectedLotQuantityInsufficient(
            BigDecimal selectedQuantity,
            BigDecimal transactionQuantity
    ) {
        return Optional.ofNullable(selectedQuantity).orElse(BigDecimal.ZERO)
                .compareTo(Optional.ofNullable(transactionQuantity).orElse(BigDecimal.ZERO)) < 0;
    }

    /**
     * A lot can only be issued from the exact storage selected on the transaction.
     * In particular, lots from two locations in the same warehouse are not interchangeable.
     */
    static boolean matchesStorage(LotMasterDTO lot, InvTransactionDTO transaction) {
        return Objects.equals(lot.getItemId(), transaction.getItemId())
                && Objects.equals(lot.getSiteId(), transaction.getSiteId())
                && Objects.equals(lot.getWarehouseId(), transaction.getWarehouseId())
                && Objects.equals(lot.getLocationId(), transaction.getLocationId());
    }

    static boolean matchesSelectedLot(LotMasterDTO lot, InvTransactionDTO transaction) {
        return (transaction.getLotId() == null || Objects.equals(lot.getId(), transaction.getLotId()))
                && (ObjectUtils.isEmpty(transaction.getLotCode())
                || StringUtils.equalsIgnoreCase(lot.getCode(), transaction.getLotCode()));
    }

    public static boolean isNotExpired(Instant expiredAt, Instant businessTime) {
        return expiredAt == null || expiredAt.isAfter(businessTime == null ? Instant.now() : businessTime);
    }

    static boolean requiresUnexpiredLot(String transaction) {
        if (transaction == null) return false;
        if (ApplicationConstants.TransactionType.ADJ_OUT.getValue().equalsIgnoreCase(transaction)) {
            // Điều chỉnh giảm là lối ra có kiểm soát để tiêu hủy/xử lý tồn hết hạn.
            return false;
        }
        return Stream.concat(
                        ApplicationConstants.TransactionType.OUTBOUND_TYPES.stream(),
                        ApplicationConstants.TransactionType.TRANSFER_TYPES.stream())
                .anyMatch(value -> value.equalsIgnoreCase(transaction));
    }

    private static Instant effectiveBusinessTime(Instant transDate, RequestContext context) {
        Instant now = context.getRequestTime() == null ? Instant.now() : context.getRequestTime();
        return transDate != null && transDate.isAfter(now) ? transDate : now;
    }

    static boolean restrictToSelectedLot(String pricingMethod) {
        return ApplicationConstants.PricingMethod.isSpecificLotSelection(pricingMethod);
    }

    /**
     * MANUAL_SPECIFIC_COST chỉ dùng lô để xác định lớp tồn cần trừ; giá xuất phải do
     * người dùng truyền trên transaction và không được âm thầm fallback về giá lô.
     */
    static BigDecimal resolveIssueCost(
            InvTransactionDTO transaction,
            LotMasterDTO lot,
            String pricingMethod,
            BigDecimal resolvedCost
    ) {
        if (!ApplicationConstants.PricingMethod.isManualSpecificCost(pricingMethod)) {
            return Optional.ofNullable(resolvedCost).orElse(BigDecimal.ZERO);
        }

        BigDecimal manualCost = transaction == null ? null : transaction.getUnitCost();
        if (manualCost == null || manualCost.compareTo(BigDecimal.ZERO) == 0) {
            return Optional.ofNullable(resolvedCost).orElse(BigDecimal.ZERO);
        }
        if (manualCost.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_unit_cost_required);
        }
        return manualCost;
    }

    /**
     * Giá UI nhập trên lô được chọn được ưu tiên; bỏ trống thì dùng giá gốc của lô.
     */
    static BigDecimal resolveSelectedLotIssueCost(
            String pricingMethod,
            BigDecimal requestedUnitCost,
            BigDecimal originalLotUnitCost
    ) {
        if (!ApplicationConstants.PricingMethod.isManualSpecificCost(pricingMethod)) {
            return Optional.ofNullable(originalLotUnitCost).orElse(BigDecimal.ZERO);
        }
        if (requestedUnitCost == null || requestedUnitCost.compareTo(BigDecimal.ZERO) == 0) {
            return Optional.ofNullable(originalLotUnitCost).orElse(BigDecimal.ZERO);
        }
        if (requestedUnitCost.compareTo(BigDecimal.ZERO) < 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.item_transaction_unit_cost_required);
        }
        return requestedUnitCost;
    }

    /**
     * Tổng hợp nhiều lớp lô về một dòng xuất MANUAL_SPECIFIC_COST.
     * <p>
     * Công thức:
     * - manualAmount    = SUM(lot.quantity * lot.unitCost)
     * - inventoryAmount = SUM(lot.quantity * lot.unitCostAtTime)
     * - variance        = manualAmount - inventoryAmount
     * - transaction.unitCost = manualAmount / tổng số lượng (đơn giá bình quân hiển thị)
     * <p>
     * Ví dụ: lô A xuất 4, giá gốc 10, giá tay 15; lô B xuất 6, giá gốc 20, giá tay 25.
     * manualAmount = 4*15 + 6*25 = 210; inventoryAmount = 4*10 + 6*20 = 160;
     * variance = 50 và unitCost tổng hợp = 210/10 = 21.
     * Không cần lưu variance trên từng lot_transaction vì có thể tính bằng
     * lot.quantity * (lot.unitCost - lot.unitCostAtTime).
     */
    static void updateManualSpecificCostRollup(
            InvTransactionDTO transaction,
            String pricingMethod,
            BigDecimal manualAmount,
            BigDecimal inventoryAmount,
            BigDecimal quantity
    ) {
        if (!ApplicationConstants.PricingMethod.isManualSpecificCost(pricingMethod)) {
            return;
        }
        BigDecimal safeQuantity = Optional.ofNullable(quantity).orElse(BigDecimal.ZERO);
        BigDecimal safeManualAmount = Optional.ofNullable(manualAmount).orElse(BigDecimal.ZERO);
        BigDecimal safeInventoryAmount = Optional.ofNullable(inventoryAmount).orElse(BigDecimal.ZERO);
        transaction.setTotalAmount(safeManualAmount);
        transaction.setCostVarianceAmount(safeManualAmount.subtract(safeInventoryAmount));
        if (safeQuantity.compareTo(BigDecimal.ZERO) > 0) {
            transaction.setUnitCost(safeManualAmount.divide(safeQuantity, MathContext.DECIMAL128));
        }
    }

    private BigDecimal getPriceCommon(
            boolean isCompany,
            LotMasterDTO lot,
            String pricingMethod,
            Map<String, ItemSiteDTO> itemSiteDTOByMap,
            boolean isReturnCase,
            BigDecimal configuredStandardCost
    ) {
        String itemSiteKey = isCompany
                ? StringUtils.buildMultiKey(lot.getUnit(), lot.getItemId(), 0L)
                : StringUtils.buildMultiKey(lot.getUnit(), lot.getItemId(), lot.getSiteId());

        ItemSiteDTO itemSite = itemSiteDTOByMap.get(itemSiteKey);
        if (ObjectUtils.isEmpty(pricingMethod)) return BigDecimal.ZERO;

        if (ApplicationConstants.PricingMethod.isStandardCost(pricingMethod)) {
            return Optional.ofNullable(lot.getUnitCost()).orElse(BigDecimal.ZERO);
        }
        if (ObjectUtils.isEmpty(itemSite)) return BigDecimal.ZERO;

        String method = StringUtils.upperCase(pricingMethod, Locale.ROOT);

        // phân nhánh theo loại case
        return isReturnCase
                ? getPriceForReturn(lot, itemSite, method)
                : getPriceForNormal(lot, itemSite, method);
    }

    static BigDecimal getPriceForNormal(
            LotMasterDTO lot,
            ItemSiteDTO itemSite,
            String method
    ) {
        ApplicationConstants.PricingMethod pricingMethod = ApplicationConstants.PricingMethod.fromValue(method);

        return switch (pricingMethod) {
            case NO_COST -> BigDecimal.ZERO;
            case STANDARD_COST -> itemSite.getStandardCost();
            case MOVING_AVERAGE, AVERAGE_PERIOD -> itemSite.getAverageCost();
            // Giá thủ công được resolve từ transaction trước khi vào hàm này.
            case FIFO, LIFO, FEFO, LOT, MANUAL_SPECIFIC_COST -> lot.getUnitCost();
        };
    }

    static BigDecimal getPriceForReturn(
            LotMasterDTO lot,
            ItemSiteDTO itemSite,
            String method
    ) {
        ApplicationConstants.PricingMethod pricingMethod = ApplicationConstants.PricingMethod.fromValue(method);

        return switch (pricingMethod) {
            case NO_COST -> BigDecimal.ZERO;
            case STANDARD_COST -> itemSite.getStandardCost();
            case MOVING_AVERAGE, AVERAGE_PERIOD, FIFO, LIFO, FEFO, LOT, MANUAL_SPECIFIC_COST -> lot.getUnitCost();
        };
    }

    static boolean usesOriginalLotCost(String transType) {
        return ApplicationConstants.TransactionType.GI_RET.getValue().equalsIgnoreCase(transType);
    }

    // Comparator FEFO / FIFO / LIFO
    public static Comparator<LotMasterDTO> issueComparator(String pricingMethod) {
        Comparator<Instant> ascendingDate = Comparator.nullsLast(Comparator.naturalOrder());
        Comparator<Instant> descendingDate = Comparator.nullsLast(Comparator.reverseOrder());
        Comparator<Long> ascendingId = Comparator.nullsLast(Comparator.naturalOrder());
        Comparator<Long> descendingId = Comparator.nullsLast(Comparator.reverseOrder());

        Comparator<LotMasterDTO> fifo = Comparator
                .comparing(LotMasterDTO::getReceiverDate, ascendingDate)
                .thenComparing(LotMasterDTO::getCreateDate, ascendingDate)
                .thenComparing(LotMasterDTO::getId, ascendingId);
        Comparator<LotMasterDTO> lifo = Comparator
                .comparing(LotMasterDTO::getReceiverDate, descendingDate)
                .thenComparing(LotMasterDTO::getCreateDate, descendingDate)
                .thenComparing(LotMasterDTO::getId, descendingId);

        if (ObjectUtils.isEmpty(pricingMethod)) {
            return fifo;
        }

        ApplicationConstants.PricingMethod method = ApplicationConstants.PricingMethod.fromValue(
                pricingMethod.trim().toUpperCase(Locale.ROOT));

        return switch (method) {
            case FEFO -> Comparator
                    .comparing(LotMasterDTO::getExpiredDate, ascendingDate)
                    .thenComparing(fifo);
            case LIFO -> lifo;
            default -> fifo;
        };
    }

    @Transactional(readOnly = true)
    public Map<Long, LotMasterDTO> getLotMasterDTOByIds(
            RequestContext context,
            Set<Long> lotIds
    ) {
        if (ObjectUtils.isEmpty(lotIds)) {
            return Collections.emptyMap();
        }
        try (Stream<LotMasterDTO> stream = mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterDTOsByIds(
                context.getCompanyId(), lotIds, ApplicationConstants.ENTITY_ACTIVE)).stream()) {
            return stream.collect(Collectors.toMap(
                    LotMasterDTO::getId,
                    Function.identity(),
                    (oldValue, newValue) -> oldValue
            ));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, List<LotMasterDTO>> getLotMasterDTOGroupByIds(
            RequestContext context,
            Set<Long> itemIds,
            Set<Long> siteIds,
            Set<Long> warehouseIds
    ) {
        try (Stream<LotMaster> stream = lotMasterRepo
                .findByCompanyIdAndItemIdInAndSiteIdInAndWarehouseIdInAndStatus(
                        context.getCompanyId(), itemIds, siteIds, warehouseIds,
                        ApplicationConstants.ENTITY_ACTIVE)) {
            return stream
                    .map(lot -> MapperUtils.copy(lot, new LotMasterDTO()))
                    .collect(Collectors.groupingBy(this::buildLotGroupKey));
        }
    }

    @Transactional(readOnly = true)
    public LotMasterDTO findTransferTargetLot(
            RequestContext context,
            Long itemId,
            Long siteId,
            Long warehouseId,
            Long locationId,
            String lotCode,
            Long lotId
    ) {
        if (itemId == null || siteId == null || warehouseId == null) {
            return null;
        }

        Long storageLocationId = (locationId != null && locationId > 0) ? locationId : null;
        Optional<LotMaster> target = Optional.empty();
        if (ObjectUtils.isNotEmpty(lotCode)) {
            target = lotMasterRepo.findTransferTargetByCode(
                    context.getCompanyId(), itemId, siteId, warehouseId,
                    storageLocationId, lotCode);
        }
        if (target.isEmpty() && lotId != null && lotId > 0) {
            target = lotMasterRepo.findTransferTargetById(
                    context.getCompanyId(), itemId, siteId, warehouseId,
                    storageLocationId, lotId);
        }
        if (target.isEmpty()) {
            List<LotMaster> candidates = lotMasterRepo.findTransferTargetsByPlace(
                    context.getCompanyId(), itemId, siteId, warehouseId,
                    storageLocationId, PageRequest.of(0, 1));
            if (!candidates.isEmpty()) {
                target = Optional.of(candidates.get(0));
            }
        }

        return target.map(entity -> MapperUtils.copy(entity, new LotMasterDTO()))
                .orElse(null);
    }

    @Transactional(readOnly = true)
    public Map<Long, LotMasterDTO> getLotMasterDTOByIdsAnyStatus(
            RequestContext context, Set<Long> lotIds
    ) {
        if (ObjectUtils.isEmpty(lotIds)) {
            return Collections.emptyMap();
        }
        try (Stream<LotMasterDTO> stream = mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterDTOsByIds(
                context.getCompanyId(), lotIds, -1)).stream()) {
            return stream.collect(Collectors.toMap(
                    LotMasterDTO::getId,
                    Function.identity(),
                    (oldValue, newValue) -> oldValue));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, List<LotMasterDTO>> getLotMasterDTOGroupByIds(
            RequestContext context,
            Set<Long> itemIds,
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<Long> locationIds
    ) {
        if (ObjectUtils.isEmpty(locationIds)) {
            return getLotMasterDTOGroupByIds(context, itemIds, siteIds, warehouseIds);
        }

        try (Stream<LotMaster> stream = lotMasterRepo
                .findByCompanyIdAndItemIdInAndSiteIdInAndWarehouseIdInAndLocationIdInAndStatus(
                        context.getCompanyId(), itemIds, siteIds, warehouseIds, locationIds,
                        ApplicationConstants.ENTITY_ACTIVE)) {
            return stream
                    .map(lot -> MapperUtils.copy(lot, new LotMasterDTO()))
                    .collect(Collectors.groupingBy(this::buildLotGroupKey));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, LotMasterDTO> getLotMasterDTOByMap(
            RequestContext context,
            Set<String> lotCodes
    ) {
        if (ObjectUtils.isEmpty(lotCodes)) {
            return Collections.emptyMap();
        }
        try (Stream<LotMasterDTO> stream =
                     mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterDTOsBy(
                             context.getCompanyId(),
                             lotCodes,
                             ApplicationConstants.ENTITY_ACTIVE
                     )).stream()) {

            return stream.collect(Collectors.toMap(
                    LotMasterDTO::getCode,
                    Function.identity(),
                    (oldVal, newVal) -> oldVal
            ));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, LotMasterDTO> getLotMasterDTOByMap(
            RequestContext context,
            Set<String> lotCodes,
            Set<String> itemCodes,
            Set<String> siteCodes,
            Set<String> warehouseCodes
    ) {
        try (Stream<LotMasterDTO> stream =
                     mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterDTOsBy(
                             context.getCompanyId(),
                             lotCodes,
                             mdCatalog.itemIdsByCodes(context, itemCodes),
                             mdCatalog.siteIdsByCodes(context, siteCodes),
                             mdCatalog.warehouseIdsByCodes(context, warehouseCodes),
                             ApplicationConstants.ENTITY_ACTIVE
                     )).stream()) {

            return stream.collect(Collectors.toMap(
                    this::buildLotGroupKeyV2,
                    Function.identity(),
                    (oldVal, newVal) -> oldVal
            ));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, List<LotMasterDTO>> getLotMasterDTOGroupByMap(
            RequestContext context,
            Set<String> lotCodes,
            Set<String> itemCodes,
            Set<String> siteCodes,
            Set<String> warehouseCodes
    ) {
        try (Stream<LotMasterDTO> stream =
                     mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterDTOsBy(
                             context.getCompanyId(),
                             lotCodes,
                             mdCatalog.itemIdsByCodes(context, itemCodes),
                             mdCatalog.siteIdsByCodes(context, siteCodes),
                             mdCatalog.warehouseIdsByCodes(context, warehouseCodes),
                             ApplicationConstants.ENTITY_ACTIVE
                     )).stream()) {

            return stream.collect(Collectors.groupingBy(this::buildLotGroupKey));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, List<LotMasterDTO>> getLotMasterDTOGroupByMap(
            RequestContext context,
            Set<String> lotCodes
    ) {
        try (Stream<LotMasterDTO> stream =
                     mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterDTOsBy(
                             context.getCompanyId(),
                             lotCodes,
                             ApplicationConstants.ENTITY_ACTIVE
                     )).stream()) {

            return stream.collect(Collectors.groupingBy(this::buildLotGroupKey));
        }
    }

    @Transactional(readOnly = true)
    public Map<String, List<LotMaster>> getLotMasterGroupByMap(
            RequestContext context,
            Set<String> lotCodes,
            Set<String> itemCodes,
            Set<String> siteCodes,
            Set<String> warehouseCodes
    ) {
        try (Stream<LotMaster> stream =
                     lotMasterRepo.findDataBy(
                             context.getCompanyId(),
                             lotCodes,
                             mdCatalog.itemIdsByCodes(context, itemCodes),
                             mdCatalog.siteIdsByCodes(context, siteCodes),
                             mdCatalog.warehouseIdsByCodes(context, warehouseCodes)
                     )) {

            return stream.collect(Collectors.groupingBy(this::buildLotGroupKey));
        }
    }

    @Transactional(readOnly = true)
    public List<LotMasterDTO> getLotMasterDTOs(
            RequestContext context,
            Set<String> lotCodes,
            Set<String> itemCodes,
            Set<String> siteCodes,
            Set<String> warehouseCodes
    ) {
        try (Stream<LotMasterDTO> stream = mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterDTOsBy(
                context.getCompanyId(), lotCodes, mdCatalog.itemIdsByCodes(context, itemCodes), mdCatalog.siteIdsByCodes(context, siteCodes), mdCatalog.warehouseIdsByCodes(context, warehouseCodes), ApplicationConstants.STATUS_ACTIVE
        )).stream()) {
            return stream.toList();
        } catch (Exception e) {
            log.error("---> Error fetching LotMasterDTO list for lotCodes={}, itemCodes={}, siteCodes={}, warehouseCodes={}", lotCodes, itemCodes, siteCodes, warehouseCodes, e);
            return Collections.emptyList();
        }
    }

    @Transactional(readOnly = true)
    public List<LotMasterDTO> getLotMasterDTOs(RequestContext context, Set<Long> invTransactionIds) {
        try (Stream<LotMasterDTO> stream = mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterDTOsBy(context.getCompanyId(), invTransactionIds)).stream()) {
            return stream.toList();
        } catch (Exception e) {
            log.error("---> Error fetching LotMasterDTO list for invTransactionIds={}", invTransactionIds, e);
            return Collections.emptyList();
        }
    }

    @Transactional(readOnly = true)
    public List<LotMasterDTO> getLotMasterDTOsByCodes(RequestContext context, Set<String> lotCodes) {
        try (Stream<LotMasterDTO> stream = mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterDTOsBy(context.getCompanyId(), lotCodes, -1)).stream()) {
            return stream.toList();
        } catch (Exception e) {
            log.error("---> Error fetching LotMasterDTO list for lotCodes={}", lotCodes, e);
            return Collections.emptyList();
        }
    }

    @Transactional(readOnly = true)
    public Map<String, LotMasterDTO> getLotMasterDTOsByMap(
            RequestContext context,
            Set<String> lotCodes
    ) {
        try (Stream<LotMasterDTO> stream = mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterDTOsBy(
                context.getCompanyId(), lotCodes, -1)).stream()
        ) {
            return stream.collect(Collectors.toMap(
                    LotMasterDTO::getCode,
                    Function.identity(),
                    (existing, replacement) -> existing
            ));
        } catch (Exception e) {
            log.error("---> Error fetching LotMasterDTO map for lotCodes={}", lotCodes, e);
            return Collections.emptyMap();
        }
    }

    @Transactional(readOnly = true)
    public List<LotMasterDTO> getLotMasterListByRefIds(RequestContext context, Set<Long> refIds) {
        try (Stream<LotMasterDTO> stream = mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterByRefIds(context.getCompanyId(), refIds)).stream()) {
            return stream.toList();
        } catch (Exception e) {
            log.error("---> Error fetching LotMasterDTO list for refIds={}", refIds, e);
            return Collections.emptyList();
        }
    }

    @Transactional(readOnly = true)
    public List<LotMasterDTO> getLotMasterListByRefHeaderCodes(RequestContext context, Set<String> refHeaderCodes) {
        try (Stream<LotMasterDTO> stream = mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterByRefHeaderCodes(context.getCompanyId(), refHeaderCodes)).stream()) {
            return stream.toList();
        } catch (Exception e) {
            log.error("---> Error fetching LotMasterDTO list for refHeaderCodes={}", refHeaderCodes, e);
            return Collections.emptyList();
        }
    }

    @Transactional(readOnly = true)
    public Map<Long, LotMasterDTO> getLotMasterMapByRefIds(RequestContext context, Set<Long> refIds) {
        try (Stream<LotMasterDTO> stream = mdCatalog.readCatalogRows(context, lotMasterRepo.getLotMasterByRefIds(context.getCompanyId(), refIds)).stream()) {
            Map<Long, LotMasterDTO> result = new HashMap<>();
            stream.forEach(dto -> {
                if (dto.getInvTransactionRefId() != null) {
                    result.putIfAbsent(dto.getInvTransactionRefId(), dto);
                }
                if (dto.getInvTransactionId() != null) {
                    result.putIfAbsent(dto.getInvTransactionId(), dto);
                }
            });
            return result;
        } catch (Exception e) {
            log.error("---> Error fetching LotMasterDTO map for refIds={}", refIds, e);
            return Collections.emptyMap();
        }
    }

    @Transactional(readOnly = true)
    /** Giai đoạn 2: giữ hàm cũ để đối chiếu.
    public Page<LotMasterDTO> searchExtra(RequestContext context, LotSearch search, Pageable pageable) {
        return lotMasterRepo.searchExtra(
                context.getCompanyId(), search.getKeyword(),
                search.getLotCodes(), search.getSiteCodes(), search.getWarehouseCodes(),
                search.getLocationCodes(), search.getItemCodes(),
                search.getStatus(), pageable
        );
    }
     */
    public Page<LotMasterDTO> searchExtra(RequestContext context, LotSearch search, Pageable pageable) {
        List<LotMasterDTO> rows;
        try (Stream<LotMaster> stream = lotMasterRepo.streamSearchCandidates(context.getCompanyId(), context.getRequester(),
                catalogFilter(context, "item", search.getItemCodes()), catalogFilter(context, "site", search.getSiteCodes()),
                catalogFilter(context, "warehouse", search.getWarehouseCodes()), catalogFilter(context, "location", search.getLocationCodes()),
                search.getLotCodes(), "#", null, null, null, null, search.getStatus(), Set.of(-1L), Set.of(-2L))) {
            rows = stream.map(lot -> MapperUtils.copy(lot, new LotMasterDTO())).toList();
        }
        mdCatalog.enrichCatalogRows(context, rows);
        List<LotMasterDTO> matches = rows.stream().filter(row -> mdCatalog.unfilteredText(search.getKeyword())
                || mdCatalog.sqlContains(joinCatalog(row.getCode(), row.getItemCode()), search.getKeyword())).toList();
        List<LotMasterDTO> ordered = new ArrayList<>(matches);
        ordered.sort(Comparator.comparing(LotMasterDTO::getExpiredDate, Comparator.nullsLast(Comparator.naturalOrder())));
        Page<LotMasterDTO> page = catalogPage(ordered, pageable);
        Set<Long> headerIds = page.getContent().stream().map(LotMasterDTO::getInvHeaderId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (!headerIds.isEmpty()) {
            Map<Long, InvHeader> headers;
            try (Stream<InvHeader> stream = invHeaderRepo.findByCompanyIdAndIdIn(context.getCompanyId(), headerIds)) {
                headers = stream.collect(Collectors.toMap(InvHeader::getId, Function.identity()));
            }
            page.forEach(row -> {
                InvHeader header = headers.get(row.getInvHeaderId());
                row.setInvHeaderCode(header == null ? null : header.getCode());
            });
        }
        return page;
    }

    @Transactional(readOnly = true)
    public List<LotInventoryDTO> getLotInventory(
            RequestContext context,
            LotSearch search
    ) {
        try (Stream<LotInventoryResponse> stream =
                     lotMasterRepo.getLotInventory(
                             context.getCompanyId(), search.getRefHeaderCodes())) {
            List<LotInventoryDTO> rows = stream.map(LotInventoryDTO::toDTO).toList();
            mdCatalog.enrichCatalogRows(context, rows);
            return rows;
        }
    }

    private String buildLotGroupKeyV2(LotMasterDTO lot) {
        return StringUtils.buildKey(
                lot.getId(),
                lot.getUnit(),
                lot.getItemId(),
                lot.getSiteId(),
                lot.getWarehouseId(),
                lot.getLocationId()
        );
    }

    private String buildLotGroupKey(LotMasterDTO lot) {
        return StringUtils.buildKey(
                lot.getUnit(),
                lot.getItemId(),
                lot.getSiteId(),
                lot.getWarehouseId(),
                lot.getLocationId()
        );
    }

    private String buildLotGroupKey(LotMaster lot) {
        return StringUtils.buildKey(
                lot.getUnit(),
                lot.getItemId(),
                lot.getSiteId(),
                lot.getWarehouseId(),
                lot.getLocationId()
        );
    }

    public String buildLotGroupKey(LotTransaction lot) {
        return StringUtils.buildKey(
                lot.getUnit(),
                lot.getItemId(),
                lot.getSiteId(),
                lot.getWarehouseId(),
                lot.getLocationId()
        );
    }


    /** PICK mang ID thật; đọc Item/quy đổi và số dư theo tập trước khi tính, ghi tồn theo batch cuối. */
    private void releasePickAllocations(RequestContext context, List<LotTransaction> actions) {
        Set<Long> itemIds=actions.stream().map(LotTransaction::getItemId).collect(Collectors.toSet());
        Set<Long> warehouseIds=actions.stream().map(LotTransaction::getWarehouseId).collect(Collectors.toSet());
        Set<Long> siteIds=actions.stream().map(LotTransaction::getSiteId).collect(Collectors.toSet());
        Map<Long,ItemDTO> items=mdCatalog.itemsWithExchangesByIds(context,itemIds);
        Map<String,ItemWarehouse> stocks;
        try (Stream<ItemWarehouse> stream=itemWarehouseRepo.findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(
                context.getCompanyId(),itemIds,warehouseIds,siteIds)) {
            stocks=stream.collect(Collectors.toMap(stock -> StringUtils.buildMultiKey(stock.getItemId(),stock.getWarehouseId(),
                    stock.getSiteId(),stock.getUnit()),Function.identity(),(first,replacement) -> first));
        }
        Map<Long,ItemWarehouse> changed=new LinkedHashMap<>();
        for (LotTransaction action:actions) {
            ItemDTO item=items.get(action.getItemId());
            if (item==null || action.getQuantity()==null) {
                continue;
            }
            ItemWarehouse stock=stocks.get(StringUtils.buildMultiKey(action.getItemId(),action.getWarehouseId(),
                    action.getSiteId(),item.getUnit()));
            if (stock==null) {
                continue;
            }
            BigDecimal quantity=mdItemExchangeService.convertQuantity(context,item.getCode(),action.getUnit(),
                    item.getUnit(),action.getQuantity(),item);
            BigDecimal allocated=Optional.ofNullable(stock.getAllocated()).orElse(BigDecimal.ZERO)
                    .subtract(quantity).max(BigDecimal.ZERO);
            stock.setAllocated(allocated);
            stock.setAvailable(Optional.ofNullable(stock.getOnHand()).orElse(BigDecimal.ZERO).subtract(allocated));
            stock.setUpdateBy(context.getRequester());
            stock.setModifiedDate(context.getRequestTime());
            changed.put(stock.getId(),stock);
        }
        if (!changed.isEmpty()) {
            itemWarehouseRepo.saveAll(changed.values());
        }
    }

    private Set<Long> catalogFilter(RequestContext context, String kind, Set<String> codes) {
        if (codes.contains("#")) return Set.of(-1L);
        return switch (kind) {
            case "item" -> mdCatalog.itemIdsByCodes(context, codes);
            case "site" -> mdCatalog.siteIdsByCodes(context, codes);
            case "warehouse" -> mdCatalog.warehouseIdsByCodes(context, codes);
            case "location" -> mdCatalog.locationIdsByCodes(context, codes);
            default -> throw new IllegalArgumentException("Unsupported catalog: " + kind);
        };
    }

    private Set<Long> intersectCatalogIds(Set<Long> first, Set<Long> second) {
        if (first.contains(-1L)) return second;
        if (second.contains(-1L)) return first;
        Set<Long> ids = new HashSet<>(first);
        ids.retainAll(second);
        return idsOrNoMatch(ids);
    }

    private Set<Long> idsOrNoMatch(Set<Long> ids) { return ids.isEmpty() ? Set.of(-2L) : ids; }

    private String joinCatalog(String... values) {
        return Arrays.stream(values).map(value -> value == null ? "" : value).collect(Collectors.joining());
    }

    private <T> Page<T> catalogPage(List<T> rows, Pageable pageable) {
        if (pageable.isUnpaged()) return new PageImpl<>(rows);
        int start = (int) Math.min(pageable.getOffset(), rows.size());
        int end = (int) Math.min((long) start + pageable.getPageSize(), rows.size());
        return new PageImpl<>(rows.subList(start, end), pageable, rows.size());
    }
}
