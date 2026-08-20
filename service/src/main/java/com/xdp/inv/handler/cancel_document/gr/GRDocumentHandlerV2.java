package com.xdp.inv.handler.cancel_document.gr;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.handler.cancel_document.process.AbstractDocumentHandlerV2;
import com.xdp.inv.handler.cancel_document.process.CancellationSourceData;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.service.PoReceivingBalanceService;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Hủy GR theo nguyên tắc chỉ được hoàn tác một phiếu nhập chưa từng bị sử dụng.
 * Chỉ cần lot xuất hiện trong bất kỳ {@code lot_transaction.lot_id} nào (GI, điều
 * chỉnh, điều chuyển...) thì GR bị chặn. Đồng thời {@code available} phải còn bằng
 * {@code quantity} gốc của lot và tồn warehouse phải đủ để trừ.
 */
@Component
public class GRDocumentHandlerV2 extends AbstractDocumentHandlerV2 {

    @Autowired
    private SharedRefUsagePoAPI refUsagePoApi;
    @Autowired
    private SharedGrHeaderAPI grHeaderApi;
    @Autowired
    private PoReceivingBalanceService receivingBalanceService;

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GR.name();
    }

    @Override
    /** Kiểm tra lot chưa dùng, chưa giảm số lượng, tồn warehouse và liên kết AP. */
    protected void validate(RequestContext context, CancellationSourceData source, boolean creating) {
        List<InvTransactionDTO> transactions = source.transactionsByHeader().values().stream()
                .flatMap(Collection::stream).toList();
        Set<Long> lotIds = transactions.stream().map(InvTransactionDTO::getLotId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> used = lotIds.isEmpty() ? Set.of()
                : lotTransactionRepo.findUsedLotIds(context.getCompanyId(), lotIds);
        Map<Long, BigDecimal> lotDemand = new HashMap<>();
        Map<String, BigDecimal> warehouseDemand = new HashMap<>();
        Map<String, BigDecimal> siteDemand = new HashMap<>();
        for (InvTransactionDTO tx : transactions) {
            LotMasterDTO lot = source.lotsById().get(tx.getLotId());
            if (lot == null) throw new BusinessException(ValidationCode.lot_not_found);
            if (used.contains(lot.getId())) throw new BusinessException(
                    ValidationCode.inv_transaction_validate_not_found_check_row_header_used,
                    source.headers().get(tx.getInvHeaderId()).getCode());
            if (lot.getQuantity() == null || lot.getAvailable() == null
                    || lot.getAvailable().compareTo(lot.getQuantity()) != 0) {
                throw new BusinessException(
                        ValidationCode.inv_transaction_validate_not_found_check_row_lot_enough_quantity,
                        lot.getCode());
            }
            BigDecimal quantity = movementQuantity(tx);
            if (quantity.signum() <= 0)
                throw new BusinessException(
                        ValidationCode.inv_transaction_validate_not_found_check_row_lot_enough_quantity,
                        lot.getCode());
            lotDemand.merge(lot.getId(), quantity, BigDecimal::add);
            String warehouseKey = CancellationSourceData.warehouseKey(tx);
            ItemWarehouseDTO warehouse = source.warehousesByIdentity().get(warehouseKey);
            if (warehouse == null) throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
            warehouseDemand.merge(warehouseKey, quantity, BigDecimal::add);
            String siteKey = CancellationSourceData.siteKey(source.companyLevel(), tx);
            if (!source.sitesByIdentity().containsKey(siteKey))
                throw new BusinessException(ValidationCode.item_site_validate_not_found);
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
                    || safe(warehouse.getOnHand()).compareTo(demand) < 0)
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_enough);
        });
        lotDemand.forEach((lotId, demand) -> {
            LotMasterDTO lot = source.lotsById().get(lotId);
            if (demand.compareTo(lot.getQuantity()) != 0)
                throw new BusinessException(
                        ValidationCode.inv_transaction_validate_not_found_check_row_lot_enough_quantity,
                        lot.getCode());
        });
        siteDemand.forEach((key, demand) -> {
            if (safe(source.sitesByIdentity().get(key).getAvailable()).compareTo(demand) < 0)
                throw new BusinessException(ValidationCode.item_site_validate_not_enough_quantity);
        });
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
                result.getLotHistories().add(LotHistoryDTO.buildHistory(
                        lot, oldLot, header, tx, quantity, ApplicationConstants.Command.DECREASE.name()));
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
        if (!grCodes.isEmpty()) transactionRepo
                .getInfoCancelDocumentByRefUsageGRPO(context.getCompanyId(), grCodes)
                .forEach(usage -> result.getPoRefUsages().add(toPoUsage(usage)));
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
            if (site == null) throw new BusinessException(ValidationCode.item_site_validate_not_found);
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
        return source.values().stream().collect(Collectors.toMap(LotMasterDTO::getId, lot -> MapperUtils.copy(lot, new LotMasterDTO())));
    }

    private Map<String, ItemWarehouseDTO> copyWarehouses(Map<String, ItemWarehouseDTO> source) {
        return source.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, e -> MapperUtils.copy(e.getValue(), new ItemWarehouseDTO())));
    }

    private Map<String, ItemSiteDTO> copySites(Map<String, ItemSiteDTO> source) {
        return source.entrySet().stream().collect(Collectors.toMap(Map.Entry::getKey, e -> MapperUtils.copy(e.getValue(), new ItemSiteDTO())));
    }

    @Override
    /* Sau commit mới hoàn lại PO usage, trạng thái GR/PO và đồng bộ ERP-GL. */
    protected void afterInventoryCommitted(RequestContext context, List<InvHeaderDTO> headers,
                                           DocumentResult result) {
        Set<String> grCodes = headers.stream().map(InvHeaderDTO::getRefCode)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        if (!result.getPoRefUsages().isEmpty()) {
            refUsagePoApi.processCancelOther(context, result.getPoRefUsages());
            grHeaderApi.cancelDataWithInvAndFM(context, grCodes);
            receivingBalanceService.syncFromGrHeaderCodes(context, grCodes);
        }
        super.afterInventoryCommitted(context, headers, result);
    }
}
