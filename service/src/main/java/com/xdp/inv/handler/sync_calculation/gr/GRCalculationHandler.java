package com.xdp.inv.handler.sync_calculation.gr;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.handler.ref_usage.RefUsagePoProcessor;
import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.handler.sync_calculation.common.CalculationValidator;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.ManualLotReceiptResolver;
import com.xdp.inv.service.ManualLotReceiptResolver.ReceiptBatch;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.request.service.inbound.WmsInboundRequestExecutionService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.request.HeaderRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.GenCodeType;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import jakarta.transaction.Transactional;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.math.MathContext;
import java.sql.Connection;
import java.util.*;
import java.util.stream.Collectors;

/**
 * GR - Goods Receive: Nhap hang
 * Khi phe duyet:
 * - Tinh toan lai So luong hang theo Don vi tinh tren tung Warehouse (ItemWarehouse)
 * - Tinh toan lai gia cua Item tren ItemSite theo pricing method (AVG, FIFO, LIFO , FEFO)
 * - Phan nay chi tinh AVG (Gia trung binh)
 */
@Component
@Slf4j
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class GRCalculationHandler
        extends AbstractCalculationHandler
        implements CalculationHandler<InvHeaderDTO> {

    private final GrPoRefService grPoReferences;

    public GRCalculationHandler(GrPoRefService grPoReferences) {
        this.grPoReferences = grPoReferences;
    }

    @Autowired
    private RefUsagePoProcessor refUsagePoProcessor;

    @Autowired
    private WmsTaskService wmsTaskService;

    @Autowired
    private WmsConfigService wmsConfigService;

    @Autowired
    private WmsInboundRequestExecutionService inboundRequestExecutionService;

    @Autowired
    private SerialFacade serialFacade;

    @Autowired
    private ManualLotReceiptResolver manualLotReceiptResolver;

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GR.name();
    }

    @Override
    @Transactional
    public Map<String, Object> calculate(RequestContext context, Integer prevStatus, InvHeaderDTO header,
                                         boolean isThrow) {
        Map<String, Object> validate = CalculationValidator.validate(
                header, prevStatus, getType(), checkApprovedStatuses, isThrow
        );

        List<InvTransactionDTO> transactions = loadPostingTransactions(context, header);
        applyStoredBaseSnapshots(context, header.getId(), transactions);

        CalculationResult result = CalculationResult.builder()
                .validate(validate)
                .invTransactions(transactions)
                .build();

        // Xu ly tinh toan du lieu
        boolean legacyPendingReceipt = ApplicationConstants.STATUS_PENDING.equals(prevStatus) && !header.isNew()
                && ApplicationConstants.TransactionType.GR.getValue().equals(header.getTransaction())
                && !ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.getRefType());
        processCalculation(context, header, result, false, isThrow, legacyPendingReceipt);

        validate = result.getValidate();

        if ("error".equals(validate.get("status"))) {
            return validate;
        }

        // Kiểm tra tham chiếu và cập nhật tiến độ REQ-GR trước ranh giới commit JDBC batch.
        inboundRequestExecutionService.validateAndUpdateProgress(context, header, transactions);

        super.saveBatchAll(context, header, result, false);

        // Xu ly serial
        serialFacade.approve(context, header);

        processWarehouseLogisticsAfterApproval(context, header, transactions);

        return validate;
    }

    /**
     * Nap snapshot quy doi bang mot truy van theo lo. Neu du lieu cu thieu mot
     * trong hai truong thi bo ca cap de buoc tinh toan fallback theo Item hien tai.
     */
    private void applyStoredBaseSnapshots(
            RequestContext context,
            Long headerId,
            List<InvTransactionDTO> transactions
    ) {
        Map<Long, InvTransaction> snapshots = invTransactionRepo
                .findByCompanyIdAndInvHeaderIdIn(context.getCompanyId(), Set.of(headerId))
                .stream()
                .collect(Collectors.toMap(InvTransaction::getId, transaction -> transaction));

        transactions.forEach(transaction -> {
            InvTransaction snapshot = snapshots.get(transaction.getId());
            transaction.setReceiptOrderQuantity(snapshot == null ? null : snapshot.getReceiptOrderQuantity());
            boolean complete = snapshot != null
                    && snapshot.getBaseQuantity() != null
                    && ObjectUtils.isNotEmpty(snapshot.getBaseUnit());
            transaction.setBaseQuantity(complete ? snapshot.getBaseQuantity() : null);
            transaction.setUnitBase(complete ? snapshot.getBaseUnit() : null);
        });
    }

    @Override
    @Transactional
    public Map<String, Object> calculateSync(RequestContext context, HeaderRequest request, boolean isThrow) {
        if (ObjectUtils.isEmpty(request)) {
            return null;
        }

        InvHeaderDTO header = request.getHeader();
        List<InvTransactionDTO> invTransactions = request.getInvTransactions();
        List<InvAccountingDTO> invAccountings = request.getInvAccountings();

        Map<String, Object> validate = CalculationValidator.validate(
                header, ApplicationConstants.STATUS_NEW, getType(), checkApprovedStatuses, isThrow
        );

        CalculationResult result = CalculationResult.builder()
                .validate(validate)
                .invTransactions(invTransactions)
                .invAccountings(invAccountings)
                .build();

        // Xu ly tinh toan du lieu
        processCalculation(context, header, result, true, isThrow, false);

        validate = result.getValidate();

        if ("error".equals(validate.get("status"))) {
            return validate;
        }

        // Luồng đồng bộ vẫn dùng cùng quy tắc REQ-GR như luồng duyệt thông thường.
        inboundRequestExecutionService.validateAndUpdateProgress(
                context,
                header,
                invTransactions
        );

        super.saveBatchAll(context, header, result, true);

        processWarehouseLogisticsAfterApproval(context, header, invTransactions);

        return validate;
    }

    private void processWarehouseLogisticsAfterApproval(
            RequestContext context,
            InvHeaderDTO header,
            List<InvTransactionDTO> transactions
    ) {
        TenantWmsConfig config = resolveWmsConfig(context, header);
        if (config == null || !config.isEnableWarehouseLogistics()) {
            return;
        }

        ApplicationConstants.PutAwayCreationMode creationMode =
                ApplicationConstants.PutAwayCreationMode.fromCode(config.getPutAwayCreationMode());
        if (creationMode == ApplicationConstants.PutAwayCreationMode.AUTO_CREATE) {
            autoCompletePutAwayAfterCommit(context, header.getCode());
        } else {
            log.info("Skipped auto-generating Put Away Task for GR code {} because mode is MANUAL",
                    header.getCode());
        }
    }

    private void autoCompletePutAwayAfterCommit(RequestContext context, String grCode) {
        Runnable action = () -> {
            try {
                wmsTaskService.autoCompletePutAwayAfterGrApproval(context, grCode);
                log.info("Auto-generated and completed Put Away Task for GR code: {}", grCode);
            } catch (RuntimeException exception) {
                log.error("Cannot auto-complete Put Away Task for approved GR code: {}", grCode, exception);
            }
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            action.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                action.run();
            }
        });
    }

    private TenantWmsConfig resolveWmsConfig(RequestContext context, InvHeaderDTO header) {
        return header.getData() != null
                && header.getData().containsKey(WmsConfigService.SNAPSHOT_KEY)
                ? wmsConfigService.getWmsConfig(context, header.getData(), header.getDocumentDate())
                : wmsConfigService.getWmsConfig(context);
    }

    private void processCalculation(
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult result,
            boolean isSourceOther,
            boolean isThrow,
            boolean legacyPendingReceipt
    ) {
        if (ObjectUtils.isEmpty(result)) {
            return;
        }

        Map<String, Object> validate = result.getValidate();
        List<InvTransactionDTO> invTransactions = result.getInvTransactions();

        if (ObjectUtils.isEmpty(invTransactions)) {
            ValidateUtils.handleError(validate, ApplicationConstants.ValidationCode.not_found_data, isThrow);
            result.setValidate(validate);
            return;
        }

        // Cau hinh theo Hang hoa hoac Nha may
        boolean isCompany = configService.isCompany(context);

        List<ItemWarehouseHistoryDTO> processItemWarehouseHistories = new ArrayList<>();
        List<ItemSiteDTO> processItemSites = new ArrayList<>();
        List<ItemSiteHistoryDTO> processItemSiteHistories = new ArrayList<>();
        List<LotMasterDTO> processLotMasters = new ArrayList<>();
        List<LotMasterDTO> receiptLotMovements = new ArrayList<>();
        List<LotHistoryDTO> processLotHistories = new ArrayList<>();
        Map<String, BigDecimal> totalAvailableByMap = new HashMap<>();

        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> locationIds = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<String> refHeaderCodes = new HashSet<>();

        // Lay danh sach va Map Item tu InvTransaction
        Map<String, List<InvTransactionDTO>> invTransactionDTOGroupByMap = new HashMap<>();
        Map<String, InvTransactionDTO> lastInvTransactionDTOByMap = new HashMap<>();
        Map<String, String> pricingMethodByMap = new HashMap<>();

        Set<Long> filterItemIds = invTransactions.stream()
                .filter(Objects::nonNull)
                .map(InvTransactionDTO::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ItemDTO> itemDTOMap = mdCatalog.itemsWithExchangesByIds(context, filterItemIds);

        if (!isSourceOther && ApplicationConstants.TransactionType.GR_PO.getValue().equals(header.getTransType())
                && !ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.getRefType())) {
            // Duyệt tay chốt lại lượng trước lần nhập này. Auto đã tính từ nguồn ở GrSyncHandler.
            grPoReferences.captureReceiptOrderQuantities(context, MapperUtils.copy(header, new InvHeader()),
                    invTransactions, itemDTOMap);
        }

        // Nạp/khóa lô đã chọn trước vòng tính; GR-PO auto tạo catalog riêng từng dòng trong RAM.
        ReceiptBatch manualReceipts = invTransactions.stream()
                .filter(Objects::nonNull)
                .anyMatch(line -> Boolean.TRUE.equals(line.getUseManualLot()))
                ? manualLotReceiptResolver.prepare(context, header, invTransactions,
                line -> generateCode(context, Map.of(GenCodeType.ITEM.getValue(), line.getItemCode())),
                legacyPendingReceipt ? itemDTOMap : Map.of())
                : ReceiptBatch.empty(context.getCompanyId());
        for (InvTransactionDTO tranDTO : invTransactions) {
            Map<String, Object> unitValidation =
                    validateAndNormalizeCalculationUnit(tranDTO, validate, isThrow);
            if ("error".equals(unitValidation.get("status"))) {
                result.setValidate(unitValidation);
                return;
            }

            Optional.ofNullable(tranDTO.getRefHeaderCode()).ifPresent(refHeaderCodes::add);
            Optional.ofNullable(tranDTO.getSiteId()).ifPresent(siteIds::add);
            Optional.ofNullable(tranDTO.getWarehouseId()).ifPresent(warehouseIds::add);
            Optional.ofNullable(tranDTO.getLocationId()).ifPresent(locationIds::add);
            Optional.ofNullable(tranDTO.getItemId()).ifPresent(itemIds::add);

            ItemDTO itemDTO = itemDTOMap.getOrDefault(tranDTO.getItemId(), new ItemDTO());
            ApplicationConstants.ValidationCode itemError = ValidateUtils.inventoryItemError(itemDTO);
            if (itemError != null) {
                result.setValidate(ValidateUtils.handleError(validate,
                        itemError, isThrow, itemDTO.getCode()));
                return;
            }
            boolean manualLot = Boolean.TRUE.equals(tranDTO.getUseManualLot());
            // Phiếu PENDING cũ thiếu policy không áp HSD Item hiện tại; vẫn kiểm ngày và lô thực tế.
            ReceiptExpiryPolicy.validateStoredForApproval(tranDTO, header.getTransDate(),
                    legacyPendingReceipt ? itemDTO : null);
            ReceiptExpiryPolicy.validateDates(tranDTO, header.getTransDate(), context.getRequestTime());
            String lotCode = manualLot
                    ? null
                    : generateCode(context, Map.of(GenCodeType.ITEM.getValue(), tranDTO.getItemCode()));
            LotMasterDTO lotMasterDTO = LotMasterDTO.build(header, tranDTO, lotCode);

            log.debug("---> [GR][lot] after build: lotCode={} itemId={} qty={} available={} unit='{}' unitCost={}",
                    lotCode, tranDTO.getItemId(), tranDTO.getQuantity(), lotMasterDTO.getAvailable(),
                    tranDTO.getUnit(), tranDTO.getUnitCost());

            // Thong tin hang hoa
            boolean useStoredSnapshot = tranDTO.getBaseQuantity() != null
                    && ObjectUtils.isNotEmpty(tranDTO.getUnitBase());
            String unitBase = useStoredSnapshot ? tranDTO.getUnitBase() : itemDTO.getUnit();
            String pricingMethod = resolvePricingMethod(tranDTO, itemDTO);
            tranDTO.setPricingMethod(pricingMethod);
            if (tranDTO.getStandardCost() == null) {
                tranDTO.setStandardCost(itemDTO.getStandardCost());
            }

            if (ObjectUtils.isEmpty(unitBase)) {
                ValidateUtils.handleError(validate,
                        ApplicationConstants.ValidationCode.item_validate_not_found_unit_base, isThrow);
                continue;
            }
            if (ObjectUtils.isEmpty(pricingMethod)) {
                ValidateUtils.handleError(validate,
                        ApplicationConstants.ValidationCode.item_validate_not_found_pricing_method, isThrow);
                continue;
            }

            BigDecimal originalQuantity = tranDTO.getQuantity();
            String originalUnit = tranDTO.getUnit();
            BigDecimal baseQuantity = resolveBaseQuantity(
                    context, tranDTO, itemDTO, true);
            unitBase = tranDTO.getUnitBase();

            boolean converted = !Objects.equals(unitBase, originalUnit)
                    || originalQuantity == null
                    || baseQuantity.compareTo(originalQuantity) != 0;
            BigDecimal calculationUnitCost = tranDTO.getUnitCost();
            if (converted) {
                log.debug("---> [GR][lot] use base quantity: itemId={} from='{}' to='{}' qty={} baseQty={} snapshot={}",
                        tranDTO.getItemId(), originalUnit, unitBase, originalQuantity,
                        baseQuantity, useStoredSnapshot);
                lotMasterDTO.setQuantity(baseQuantity);
                lotMasterDTO.setAvailable(baseQuantity);
                lotMasterDTO.setUnit(unitBase);

                BigDecimal amount = tranDTO.getTotalAmount()
                        .divide(
                                baseQuantity,
                                MathContext.DECIMAL128
                        );

                lotMasterDTO.setUnitCost(amount);
                calculationUnitCost = amount;
            } else {
                lotMasterDTO.setQuantity(baseQuantity);
                lotMasterDTO.setAvailable(baseQuantity);
                lotMasterDTO.setUnit(unitBase);
            }

            // Ban tinh ton dung don vi goc; transaction nguon van giu unit/quantity
            // ban dau de doi soat, ref usage va huy chung tu sau nay.
            InvTransactionDTO calculationTransaction = baseCalculationView(
                    tranDTO, unitBase, baseQuantity, calculationUnitCost);

            lotMasterDTO.setInvHeaderId(header.getId());
            LotMasterDTO persistedLot = lotMasterDTO;
            LotMasterDTO previousLot = null;
            if (manualLot) {
                // Resolve chỉ tính từ batch; movement/history vẫn tách riêng từng dòng.
                ManualLotReceiptResolver.ResolvedReceipt resolved = manualLotReceiptResolver.resolve(
                        context, header, calculationTransaction, lotMasterDTO, manualReceipts);
                persistedLot = resolved.master();
                previousLot = resolved.previous();
                lotMasterDTO = resolved.movement();
                LotHistoryDTO receiptHistory = LotHistoryDTO.buildHistory(
                        persistedLot, previousLot, header, calculationTransaction,
                        lotMasterDTO.getAvailable(),
                        ApplicationConstants.Command.INCREASE.name());
                // History lưu giá của movement nhập, còn persistedLot giữ WAC của
                // toàn bộ số dư MANUAL dùng chung.
                receiptHistory.setUnitCost(lotMasterDTO.getUnitCost());
                receiptHistory.setTotalAmount(lotMasterDTO.getTotalAmount());
                processLotHistories.add(receiptHistory);
            } else {
                processLotMasters.add(persistedLot);
                processLotHistories.add(LotHistoryDTO.buildHistory(
                        persistedLot, header, calculationTransaction,
                        ApplicationConstants.Command.INCREASE.name()));
            }
            receiptLotMovements.add(lotMasterDTO);

            // Group by unit + itemId + siteId
            String itemSiteKey = CalculationBusiness.buildKeyItemSite(
                    isCompany, calculationTransaction);

            // Gom group theo key
            invTransactionDTOGroupByMap
                    .computeIfAbsent(itemSiteKey, k -> new ArrayList<>())
                    .add(calculationTransaction);

            // Lay pricing method
            pricingMethodByMap.put(itemSiteKey, pricingMethod);

            // Cap nhap transaction cuoi cung theo ngay
            lastInvTransactionDTOByMap.put(itemSiteKey, calculationTransaction);

            // Gan LotId va LotCode cho Transaction
            tranDTO.setLotId(persistedLot.getId());
            tranDTO.setLotCode(persistedLot.getCode());
            tranDTO.setManufacturedAt(persistedLot.getManufacturedAt());
            tranDTO.setExpiredAt(persistedLot.getExpiredDate());
        }

        // Mỗi binding MANUAL chỉ ghi một trạng thái cuối của LotMaster, kể cả khi
        // trong cùng phiếu có nhiều dòng cùng mã lô.
        processLotMasters.addAll(manualReceipts.masters());
        result.setLotBindings(manualReceipts.bindings());
        result.setReceiptCatalogInserts(manualReceipts.catalogInserts());
        result.setReceiptCatalogUpdates(manualReceipts.catalogUpdates());

        // Lay danh sach va Map ItemWarehouse
        Map<String, ItemWarehouseDTO> itemWareHouseDTOByMap = itemWarehouseService
                .getItemWarehouseDTOByIdsMap(context, siteIds, warehouseIds, locationIds, itemIds);

        // Lay danh sach va Map ItemSite
        Map<String, ItemSiteDTO> itemSiteDTOByMap =
                itemSiteService.getItemSiteDTOByIdsMap(context, siteIds, itemIds);

        // Xu ly du lieu Tu LotMaster
        receiptLotMovements.forEach(dto -> {
            String itemWarehouseKey = CalculationBusiness.buildKeyItemWarehouse(dto);
            ItemWarehouseDTO itemWarehouseDTO = ItemWarehouseDTO.buildHistory(
                    itemWarehouseKey, header,
                    dto, Map.of(dto.getId(), dto.getInvTransactionId()), itemWareHouseDTOByMap,
                    processItemWarehouseHistories, false
            );
            itemWareHouseDTOByMap.put(itemWarehouseKey, itemWarehouseDTO);

            String itemSiteKey = CalculationBusiness.buildKeyItemSite(isCompany, dto);
            BigDecimal newAvailable = Optional.ofNullable(dto.getAvailable()).orElse(BigDecimal.ZERO);
            totalAvailableByMap.merge(itemSiteKey, newAvailable, BigDecimal::add);
        });

        // Du lieu ItemWarehouse can xu ly
        List<ItemWarehouseDTO> processItemWarehouses = new ArrayList<>(itemWareHouseDTOByMap.values());

        // Xu ly InvTransaction de tinh gia trung binh
        invTransactionDTOGroupByMap.forEach((itemSiteKey, list) -> {
            ItemSiteDTO itemSiteDTO = CalculationBusiness.processItemSiteForGR(
                    context,
                    header,
                    itemSiteKey,
                    itemSiteDTOByMap,
                    totalAvailableByMap,
                    pricingMethodByMap,
                    lastInvTransactionDTOByMap,
                    list,
                    processItemSiteHistories
            );
            processItemSites.add(itemSiteDTO);
        });

        boolean isError = validate.get("status").equals("error");
        if (isError) {
            result.setValidate(validate);
            return;
        }

        // WAC và lot_master ở phía trên vẫn dùng giá nhập thực tế. Sau khi tính xong,
        // transaction STANDARD_COST được định giá bằng giá chuẩn để nhập/xuất và báo cáo cùng một mặt bằng.
        // Kiểm tra giá chuẩn và lập map cùng một lượt trên transaction.
        Map<Long, InvTransactionDTO> txById = new HashMap<>();
        for (InvTransactionDTO transaction : invTransactions) {
            CalculationBusiness.validateStandardCostSnapshot(transaction);
            if (transaction.getId() != null) {
                txById.putIfAbsent(transaction.getId(), transaction);
            }
        }

        // Build lot_transaction cho từng lot_master vừa tạo (GR_PO nhập → +qty)

        List<LotTransactionDTO> processLotTransactions = new ArrayList<>();
        for (LotMasterDTO lot : receiptLotMovements) {
            InvTransactionDTO matchedTx = txById.get(lot.getInvTransactionId());
            if (matchedTx == null) {
                log.warn(
                        "---> [GR] lot_transaction: SKIP lotId={} code={} transactionId={} — không tìm thấy inv_transaction tương ứng",
                        lot.getId(), lot.getCode(), lot.getInvTransactionId());
                continue;
            }
            LotTransactionDTO lt = LotTransactionDTO.create(
                    context,
                    header.getId(),
                    header.getTransCode(),
                    header.getTransaction(),
                    matchedTx,
                    lot,
                    lot.getAvailable()
            );
            processLotTransactions.add(lt);
        }

        log.info("---> [GR][processCalculation] lots={} lotTransactions={} lotHistories={} invTx={}",
                processLotMasters.size(), processLotTransactions.size(),
                processLotHistories.size(), invTransactions.size());
        // Không duyệt các danh sách chỉ để ghi log khi DEBUG đang tắt.
        if (log.isDebugEnabled()) {
            processLotMasters.forEach(
                    l -> log.debug("---> [GR] lot_master: id={} code={} itemId={} available={} unitCost={}",
                            l.getId(), l.getCode(), l.getItemId(), l.getAvailable(), l.getUnitCost()));
            processLotTransactions.forEach(
                    lt -> log.debug("---> [GR] lot_transaction: id={} lotId={} qty={} unitCost={}",
                            lt.getId(), lt.getLotId(), lt.getQuantity(), lt.getUnitCost()));
        }

        result.setValidate(validate);
        result.setItemWarehouses(processItemWarehouses);
        result.setItemWarehouseHistories(processItemWarehouseHistories);
        result.setItemSites(processItemSites);
        result.setItemSiteHistories(processItemSiteHistories);
        result.setLots(processLotMasters);
        result.setLotHistories(processLotHistories);
        result.setLotTransactions(processLotTransactions);
        result.setInvTransactions(invTransactions);
        result.setRefHeaderCodes(refHeaderCodes);
    }

    static String resolvePricingMethod(InvTransactionDTO transaction, ItemDTO item) {
        return ObjectUtils.isNotEmpty(transaction.getPricingMethod())
                ? transaction.getPricingMethod()
                : item.getPricingMethod();
    }

    static InvTransactionDTO baseCalculationView(
            InvTransactionDTO source,
            String baseUnit,
            BigDecimal baseQuantity,
            BigDecimal baseUnitCost
    ) {
        InvTransactionDTO calculation = MapperUtils.copy(source, new InvTransactionDTO());
        calculation.setUnit(baseUnit);
        calculation.setQuantity(baseQuantity);
        calculation.setUnitCost(baseUnitCost);
        return calculation;
    }

    private void processQuantityGRPO(
            RequestContext context,
            InvHeaderDTO headerDTO,
            List<InvTransactionDTO> DTOs
    ) {
        processRefUsage(
                context,
                headerDTO,
                DTOs,
                ApplicationConstants.Application.scm_po_service,
                this::validRefUsage,
                dto -> {
                    return RefUsagePoDTO.builder()
                            // Nguon du lieu
                            .sourceType(ApplicationConstants.TransactionType.GR.getValue())
                            .sourceCode(dto.getRefHeaderCode())
                            .sourceTransId(dto.getRefId())
                            // Dich du lieu
                            .targetType(ApplicationConstants.TransactionType.INV_GR.getValue())
                            .targetCode(dto.getHeaderCode())
                            .targetTransId(dto.getId())
                            .targetItemId(dto.getItemId())
                            // Thong tin du lieu Dich
                            .quantity(dto.getQuantity())
                            .unit(dto.getUnit())
                            .build();
                },
                refUsagePoProcessor,
                false
        );
    }

    @Override
    public void saveBatchOptionAll(
            Connection connection,
            RequestContext context,
            InvHeaderDTO header,
            CalculationResult rs,
            boolean isSourceOther
    ) {
        // Repo gán lifecycle cùng lượt bind INSERT/UPDATE, không quét lại DTO.
        Integer workflowStatus = ApplicationConstants.TransactionType.GR_PO.getValue().equals(header.getTransType())
                && !ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(header.getRefType())
                ? header.getStatus() : null;
        // Luu du lieu Ton kho
        log.info("---> [GR][SAVE-OPT][6a] item_warehouse: save {} records",
                rs.getItemWarehouses() != null ? rs.getItemWarehouses().size() : 0);
        itemWarehouseCustomRepo.processSaveAll(connection, context, rs.getItemWarehouses());

        if (isSourceOther) {
            // Luu du lieu Giao dich
            log.info("---> [GR][SAVE-OPT][6b] inv_transaction: save {} records (isSourceOther=true → INSERT mới)",
                    rs.getInvTransactions() != null ? rs.getInvTransactions().size() : 0);
            if (workflowStatus != null) {
                invTransactionCustomRepo.processSaveAll(connection, context, rs.getInvTransactions(), workflowStatus);
            } else {
                invTransactionCustomRepo.processSaveAll(connection, context, rs.getInvTransactions());
            }

            // Luu du lieu Giao dich Lot
            log.info("---> [GR][SAVE-OPT][6b2] lot_transaction: save {} records",
                    rs.getLotTransactions() != null ? rs.getLotTransactions().size() : 0);
            if (rs.getLotTransactions() != null && !rs.getLotTransactions().isEmpty()) {
                lotTransactionCustomRepo.processSaveAll(connection, context, rs.getLotTransactions());
            } else {
                log.warn("---> [GR][SAVE-OPT][6b2] lot_transaction: EMPTY → không có biến động lô nào được ghi nhận!");
            }

            // Luu di lieu Tai khoan
            log.info("---> [GR][SAVE-OPT][6c] inv_accounting: save {} records",
                    rs.getInvAccountings() != null ? rs.getInvAccountings().size() : 0);
            invAccountingCustomRepo.processSaveAll(connection, context, rs.getInvAccountings());

            // Tong tien
            BigDecimal totalAmount = rs.getInvTransactions().stream()
                    .map(InvTransactionDTO::getTotalAmount)
                    .filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            header.setTotalAmount(totalAmount);

        } else {
            // Cap nhap lai Lot cho Giao dich (approve manual)
            log.info("---> [GR][SAVE-OPT][6b] inv_transaction: UPDATE lot_id cho {} records (approve manual)",
                    rs.getInvTransactions() != null ? rs.getInvTransactions().size() : 0);
            if (workflowStatus != null) {
                invTransactionCustomRepo.processUpdateByLot(connection, context, rs.getInvTransactions(),
                        workflowStatus);
            } else {
                invTransactionCustomRepo.processUpdateByLot(connection, context, rs.getInvTransactions());
            }

        }

        // GR-PO gui duyet da ghi usage; auto sync van ghi tai lan ghi so dau tien.
        if (isSourceOther || !ApplicationConstants.TransactionType.GR_PO.getValue().equals(header.getTransType())) {
            processQuantityGRPO(context, header, rs.getInvTransactions());
        }
    }

}
