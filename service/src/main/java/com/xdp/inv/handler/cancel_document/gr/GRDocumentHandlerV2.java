package com.xdp.inv.handler.cancel_document.gr;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.handler.cancel_document.process.AbstractDocumentHandlerV2;
import com.xdp.inv.handler.cancel_document.process.CancellationSourceData;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.inv.service.LogSyncDataService;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.response.RefUsageProjection;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import com.xdp.scm_po.sdk.dto.GrHeaderDTO;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Hủy GR theo đúng lượng của phiếu nguồn. Với LotMaster MANUAL dùng chung, một
 * phiếu chỉ được trừ phần nó đã nhập; planner sẽ replay timeline và chặn nếu việc
 * rút movement này làm âm tồn ở bất kỳ thời điểm nào.
 */
@Component
public class GRDocumentHandlerV2 extends AbstractDocumentHandlerV2 {

    private final GrPoRefService references;

    public GRDocumentHandlerV2(GrPoRefService references) {
        this.references = references;
    }

    @Autowired
    private SharedRefUsagePoAPI refUsagePoApi;
    @Autowired
    private SharedGrHeaderAPI grHeaderApi;
    @Autowired
    private PoReceivingBalanceService receivingBalanceService;
    @Autowired
    private LogSyncDataService logSyncDataService;

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GR.name();
    }

    @Override
    /** Kiểm tra đủ số dư hiện tại để rút movement nguồn, tồn warehouse và liên kết AP. */
    protected void validate(RequestContext context, CancellationSourceData source, boolean creating) {
        validatePoCancellation(context, source, creating);
        List<InvTransactionDTO> transactions = source.transactionsByHeader().values().stream()
                .flatMap(Collection::stream).toList();
        Map<Long, BigDecimal> lotDemand = new HashMap<>();
        Map<String, BigDecimal> warehouseDemand = new HashMap<>();
        Map<String, BigDecimal> siteDemand = new HashMap<>();
        for (InvTransactionDTO tx : transactions) {
            LotMasterDTO lot = source.lotsById().get(tx.getLotId());
            if (lot == null) {
                throw new BusinessException(ValidationCode.lot_not_found);
            }
            if (lot.getQuantity() == null || lot.getAvailable() == null) {
                throw new BusinessException(
                        ValidationCode.inv_transaction_validate_not_found_check_row_lot_enough_quantity,
                        lot.getCode());
            }
            BigDecimal quantity = movementQuantity(tx);
            if (quantity.signum() <= 0) {
                throw new BusinessException(
                        ValidationCode.inv_transaction_validate_not_found_check_row_lot_enough_quantity,
                        lot.getCode());
            }
            lotDemand.merge(lot.getId(), quantity, BigDecimal::add);
            String warehouseKey = CancellationSourceData.warehouseKey(tx);
            ItemWarehouseDTO warehouse = source.warehousesByIdentity().get(warehouseKey);
            if (warehouse == null) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
            }
            warehouseDemand.merge(warehouseKey, quantity, BigDecimal::add);
            String siteKey = CancellationSourceData.siteKey(source.companyLevel(), tx);
            if (!source.sitesByIdentity().containsKey(siteKey)) {
                throw new BusinessException(ValidationCode.item_site_validate_not_found);
            }
            siteDemand.merge(siteKey, quantity, BigDecimal::add);
            String invoiceKey = source.apInvoiceKeyByTransactionId().get(tx.getId());
            if (invoiceKey != null && source.apInvoicesByGrTransaction().containsKey(invoiceKey)) {
                throw new BusinessException(
                        ValidationCode.inv_transaction_validate_not_found_check_row_has_invoice_ap,
                        1, invoiceKey);
            }
        }
        warehouseDemand.forEach((key, demand) -> {
            ItemWarehouseDTO warehouse = source.warehousesByIdentity().get(key);
            if (safe(warehouse.getAvailable()).compareTo(demand) < 0
                    || safe(warehouse.getOnHand()).compareTo(demand) < 0) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_enough);
            }
        });
        lotDemand.forEach((lotId, demand) -> {
            LotMasterDTO lot = source.lotsById().get(lotId);
            if (safe(lot.getAvailable()).compareTo(demand) < 0
                    || safe(lot.getQuantity()).compareTo(demand) < 0) {
                throw new BusinessException(
                        ValidationCode.inv_transaction_validate_not_found_check_row_lot_enough_quantity,
                        lot.getCode());
            }
        });
        siteDemand.forEach((key, demand) -> {
            if (safe(source.sitesByIdentity().get(key).getAvailable()).compareTo(demand) < 0) {
                throw new BusinessException(ValidationCode.item_site_validate_not_enough_quantity);
            }
        });
    }

    private void validatePoCancellation(RequestContext context, CancellationSourceData source, boolean creating) {
        Set<String> receiptCodes = source.headers().values().stream()
                .filter(h -> ApplicationConstants.Application.scm_po_service.getValue().equals(h.getApplication()))
                .map(h -> creating ? h.getCode() : h.getRefCode()).filter(Objects::nonNull).collect(Collectors.toSet());
        if (receiptCodes.isEmpty()) {
            return;
        }
        references.lock(context);
        List<RefUsagePoDTO> refs = cancellationUsages(context, receiptCodes);
        Set<String> codes = refs.stream().map(RefUsagePoDTO::getSourceCode).collect(Collectors.toSet());
        if (codes.isEmpty()) {
            return;
        }
        List<GrHeaderDTO> sources = grHeaderApi.getByCodes(context, codes);
        Set<String> autoCodes = autoCancellationCodes(codes, sources, source.headers().values());
        if (autoCodes.isEmpty()) {
            return;
        }
        boolean otherUsage = refUsagePoApi.inventoryUsages(context, autoCodes).stream()
                .anyMatch(u -> !receiptCodes.contains(u.getTargetCode()) && safe(u.getQuantity()).signum() > 0);
        if (otherUsage || transactionRepo.countOtherGrPoReferences(context.getCompanyId(), autoCodes, receiptCodes,
                ApplicationConstants.TransactionType.GR_PO.getValue(), Set.of(ApplicationConstants.STATUS_NEW,
                        ApplicationConstants.STATUS_PENDING, ApplicationConstants.STATUS_APPROVED,
                        ApplicationConstants.STATUS_REJECTED),
                ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()) > 0) {
            throw new BusinessException(ValidationCode.gr_po_cancel_dependency);
        }
    }

    Set<String> autoCancellationCodes(Set<String> codes, List<GrHeaderDTO> sources,
                                      Collection<InvHeaderDTO> snapshots) {
        if (sources == null) {
            throw new BusinessException(ValidationCode.gr_po_reference_invalid);
        }
        Map<String, GrHeaderDTO> found = sources.stream()
                .collect(Collectors.toMap(GrHeaderDTO::getCode, source -> source));
        Set<String> autoCodes = sources.stream().filter(source -> Boolean.TRUE.equals(source.getSyncAuto()))
                .map(GrHeaderDTO::getCode).collect(Collectors.toSet());
        Map<String, InvHeaderDTO> legacy = new HashMap<>();
        for (InvHeaderDTO snapshot : snapshots) {
            Map<String, Object> data = snapshot.getData() == null ? Map.of() : snapshot.getData();
            if (!ApplicationConstants.Application.scm_po_service.getValue().equals(snapshot.getApplication())
                    || Boolean.TRUE.equals(data.get(ApplicationConstants.GR_PO_MANUAL))) {
                continue;
            }
            String code = ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue().equals(snapshot.getRefType())
                    ? snapshot.getRefCode() : snapshot.getCode();
            Object savedSource = data.get(ApplicationConstants.GR_PO_SOURCE_CODE);
            if (code != null && (savedSource == null || code.equals(savedSource))) {
                legacy.put(code, snapshot);
            }
        }
        for (String code : codes) {
            if (found.containsKey(code)) {
                continue;
            }
            InvHeaderDTO snapshot = legacy.get(code);
            if (snapshot == null) {
                throw new BusinessException(ValidationCode.gr_po_reference_invalid);
            }
            // Backup Kho legacy có thể không còn GR bên PO. Giữ mode đã lưu; legacy chưa có mode là AUTO.
            // Vẫn kiểm dependency và gọi hủy PO/FM sau commit, không giả tạo nguồn hoặc bỏ kiểm tồn/lô/AP/WAC.
            Map<String, Object> data = snapshot.getData() == null ? Map.of() : snapshot.getData();
            if (!Boolean.FALSE.equals(data.get(ApplicationConstants.GR_PO_SYNC_AUTO))) {
                autoCodes.add(code);
            }
        }
        return autoCodes;
    }

    private List<RefUsagePoDTO> cancellationUsages(RequestContext context, Set<String> receiptCodes) {
        try (Stream<RefUsageProjection> stream = transactionRepo.getInfoCancelDocumentByRefUsageGRPO(
                context.getCompanyId(), receiptCodes)) {
            return stream.map(this::toPoUsage).toList();
        }
    }

    @Override
    protected void buildCreationDetails(RequestContext context, InvHeaderDTO sourceHeader,
                                        InvTransactionDTO sourceTransaction,
                                        InvHeader cancelHeader,
                                        InvTransaction cancelTransaction,
                                        DocumentResult creation) {
        // GR chỉ được hủy khi lot chưa từng được dùng nên không tạo lot_transaction đảo.
    }

    @Override
    /**
     * Hoàn tác nhập: giảm available/onHand của kho và available của site; quantity
     * của lot được giảm vì chính giao dịch tạo số lượng gốc đang bị hoàn tác.
     */
    protected DocumentResult calculate(RequestContext context, CancellationSourceData source) {
        DocumentResult result = new DocumentResult();
        Map<Long, LotMasterDTO> lots = copyLots(source.lotsById());
        Map<String, ItemWarehouseDTO> warehouses = copyWarehouses(source.warehousesByIdentity());
        Map<String, ItemSiteDTO> sites = copySites(source.sitesByIdentity());
        for (Map.Entry<Long, List<InvTransactionDTO>> entry : source.transactionsByHeader().entrySet()) {
            InvHeaderDTO header = source.headers().get(entry.getKey());
            for (InvTransactionDTO tx : entry.getValue()) {
                BigDecimal quantity = movementQuantity(tx);
                tx.setBaseQuantity(quantity);
                LotMasterDTO lot = lots.get(tx.getLotId());
                LotMasterDTO oldLot = MapperUtils.copy(lot, new LotMasterDTO());
                lot.setAvailable(safe(lot.getAvailable()).subtract(quantity));
                LotHistoryDTO lotHistory = LotHistoryDTO.buildHistory(
                        lot, oldLot, header, tx, quantity, ApplicationConstants.Command.DECREASE.name());
                // Đây là giá của movement GR bị rút, không phải toàn bộ số dư lô dùng chung.
                BigDecimal movementUnitCost = tx.getTotalAmount() == null
                        ? safe(tx.getUnitCost())
                        : tx.getTotalAmount().divide(quantity, java.math.MathContext.DECIMAL128);
                lotHistory.setUnitCost(movementUnitCost);
                lotHistory.setTotalAmount(quantity.multiply(movementUnitCost));
                result.getLotHistories().add(lotHistory);
                ItemWarehouseDTO warehouse = warehouses.get(CancellationSourceData.warehouseKey(tx));
                ItemWarehouseDTO oldWarehouse = MapperUtils.copy(warehouse, new ItemWarehouseDTO());
                warehouse.setAvailable(safe(warehouse.getAvailable()).subtract(quantity));
                warehouse.setOnHand(safe(warehouse.getOnHand()).subtract(quantity));
                result.getItemWarehouseHistories().add(ItemWarehouseHistoryDTO.buildHistoryCancelGR(
                        header, tx, warehouse, oldWarehouse));
            }
            buildSiteHistories(header, entry.getValue(), source.companyLevel(), sites, result, false);
        }
        result.setLotMasters(new ArrayList<>(lots.values()));
        result.setItemWarehouses(new ArrayList<>(warehouses.values()));
        result.setItemSites(new ArrayList<>(sites.values()));
        Set<String> grCodes = source.headers().values().stream().map(InvHeaderDTO::getRefCode)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (!grCodes.isEmpty()) {
            result.getPoRefUsages().addAll(cancellationUsages(context, grCodes));
        }
        return result;
    }

    private RefUsagePoDTO toPoUsage(RefUsageProjection usage) {
        return RefUsagePoDTO.builder().sourceType(usage.getSourceType())
                .sourceCode(usage.getSourceCode()).sourceTransId(usage.getSourceTransId())
                .targetType(usage.getTargetType()).targetCode(usage.getTargetCode())
                .targetTransId(usage.getTargetTransId()).targetItemId(usage.getTargetItemId())
                .quantity(usage.getQuantity()).unit(usage.getUnit()).build();
    }

    private void buildSiteHistories(InvHeaderDTO header, List<InvTransactionDTO> transactions,
                                    boolean company, Map<String, ItemSiteDTO> sites,
                                    DocumentResult result, boolean increase) {
        Map<String, List<InvTransactionDTO>> grouped = transactions.stream()
                .collect(Collectors.groupingBy(tx -> CancellationSourceData.siteKey(company, tx)));
        grouped.forEach((key, movements) -> {
            ItemSiteDTO site = sites.get(key);
            if (site == null) {
                throw new BusinessException(ValidationCode.item_site_validate_not_found);
            }
            ItemSiteDTO old = MapperUtils.copy(site, new ItemSiteDTO());
            BigDecimal quantity = movements.stream().map(this::movementQuantity)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            site.setAvailable(safe(site.getAvailable()).add(increase ? quantity : quantity.negate()));
            ItemSiteHistoryDTO history = ItemSiteHistoryDTO.buildHistoryCancelGR(header, site, old);
            history.setQuantity(quantity);
            history.setTransactionIds(movements.stream().map(InvTransactionDTO::getId).toList());
            result.getItemSiteHistories().add(history);
        });
    }

    private BigDecimal movementQuantity(InvTransactionDTO tx) {
        return tx.getBaseQuantity() == null ? safe(tx.getQuantity()) : tx.getBaseQuantity();
    }

    private BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private Map<Long, LotMasterDTO> copyLots(Map<Long, LotMasterDTO> source) {
        return source.values().stream()
                .collect(Collectors.toMap(LotMasterDTO::getId, lot -> MapperUtils.copy(lot, new LotMasterDTO())));
    }

    private Map<String, ItemWarehouseDTO> copyWarehouses(Map<String, ItemWarehouseDTO> source) {
        return source.entrySet().stream().collect(
                Collectors.toMap(Map.Entry::getKey, e -> MapperUtils.copy(e.getValue(), new ItemWarehouseDTO())));
    }

    private Map<String, ItemSiteDTO> copySites(Map<String, ItemSiteDTO> source) {
        return source.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, e -> MapperUtils.copy(e.getValue(), new ItemSiteDTO())));
    }

    @Override
    /* Sau commit mới hoàn lại PO usage, trạng thái GR/PO và đồng bộ ERP-GL. */
    protected void afterInventoryCommitted(RequestContext context, List<InvHeaderDTO> headers,
                                           DocumentResult result) {
        Set<String> grCodes = headers.stream().map(InvHeaderDTO::getRefCode)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (!result.getPoRefUsages().isEmpty()) {
            // Nguon lay tu tung dong, khong dung ma phieu kho lam ma GR.
            grCodes = result.getPoRefUsages().stream().map(RefUsagePoDTO::getSourceCode)
                    .collect(Collectors.toSet());
            Set<String> callbackCodes = Set.copyOf(grCodes);
            Runnable poCallback = () -> {
                String stage = "LOOKUP_SOURCE";
                try {
                    Set<String> autoCodes = autoCancellationCodes(callbackCodes,
                            grHeaderApi.getByCodes(context, callbackCodes), headers);
                    stage = "RELEASE_USAGE";
                    refUsagePoApi.releaseOther(context, result.getPoRefUsages());
                    // Thu cong chi hoan usage; auto tiep tuc huy GR/FM theo co che cu.
                    stage = "CANCEL_GR_FM";
                    if (!autoCodes.isEmpty()) {
                        grHeaderApi.cancelDataWithInvAndFM(context, autoCodes);
                    }
                    stage = "SYNC_BALANCE";
                    receivingBalanceService.syncFromGrHeaderCodes(context, callbackCodes);
                } catch (RuntimeException failure) {
                    throw new IllegalStateException("PO callback failed after inventory commit; companyId="
                            + context.getCompanyId() + "; grCodes=" + callbackCodes + "; stage=" + stage
                            + "; inventoryDocuments=" + headers.stream().map(InvHeaderDTO::getCode).toList()
                            + "; reason=" + failure.getMessage(), failure);
                }
            };
            if (logSyncDataService == null) {
                poCallback.run();
            } else {
                String logCode = callbackCodes.stream().sorted().findFirst().orElse("GR-PO-CANCEL");
                logSyncDataService.logProcessVoid(context, logCode,
                        "GRDocumentHandlerV2.afterInventoryCommitted.po", "GR-PO", poCallback, false);
            }
        }
        super.afterInventoryCommitted(context, headers, result);
    }
}
