package com.xdp.inv.handler.cancel_document.gi;

import com.xdp.inv.handler.cancel_document.DocumentResult;
import com.xdp.inv.handler.cancel_document.process.AbstractDocumentHandlerV2;
import com.xdp.inv.handler.cancel_document.process.CancellationDownstreamGuard;
import com.xdp.inv.handler.cancel_document.process.CancellationSourceData;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MapperUtils;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Hủy GI bằng chính các dòng {@code lot_transaction} đã xuất, không suy đoán theo
 * lot code. Luồng chỉ cộng trả {@code available}; {@code lot_master.quantity} là
 * số lượng nhập ban đầu nên không được thay đổi khi hoàn tác xuất kho.
 */
@Component
public class GIDocumentHandlerV2 extends AbstractDocumentHandlerV2 {

    @Autowired
    private PoReceivingBalanceService receivingBalanceService;
    @Autowired
    private CancellationDownstreamGuard downstreamGuard;
    @Autowired
    private com.xdp.inv.service.GiDoReferenceService giDoReferenceService;

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.GI.name();
    }

    @Override
    /** Kiểm tra đủ chi tiết lot, định danh kho và liên kết AP đối với GI_RET. */
    protected void validate(RequestContext context, CancellationSourceData source, boolean creating) {
        for (Map.Entry<Long, List<InvTransactionDTO>> entry : source.transactionsByHeader().entrySet()) {
            InvHeaderDTO header = source.headers().get(entry.getKey());
            for (InvTransactionDTO tx : entry.getValue()) {
                if (ObjectUtils.isEmpty(tx.getLotTransactions()))
                    throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
                boolean hasPositiveMovement = false;
                BigDecimal lotQuantity = BigDecimal.ZERO;
                for (LotTransactionDTO movement : tx.getLotTransactions()) {
                    LotMasterDTO lot = source.lotsById().get(movement.getLotId());
                    if (lot == null) throw new BusinessException(ValidationCode.lot_not_found);
                    // Lot transaction quantity bằng 0 là dòng phân bổ cũ đã hết,
                    // không tạo ra biến động nên bỏ qua khi hoàn GI. Chỉ quantity âm
                    // hoặc toàn bộ transaction không có dòng dương mới là dữ liệu lỗi.
                    if (movement.getQuantity() == null || movement.getQuantity().signum() < 0)
                        throw new BusinessException(
                                ValidationCode.inv_transaction_validate_not_found_check_row_lot_enough_quantity,
                                lot.getCode());
                    if (movement.getQuantity().signum() == 0) continue;
                    hasPositiveMovement = true;
                    lotQuantity = lotQuantity.add(movement.getQuantity());
                    if (!source.warehousesByIdentity().containsKey(
                            CancellationSourceData.warehouseKey(movement)))
                        throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
                    if (!source.sitesByIdentity().containsKey(
                            CancellationSourceData.siteKey(source.companyLevel(), movement)))
                        throw new BusinessException(ValidationCode.item_site_validate_not_found);
                }
                if ("GI-RET".equals(header.getTransType())) {
                    String invoiceKey = source.apInvoiceKeyByTransactionId().get(tx.getId());
                    if (invoiceKey != null && source.apInvoicesByGrTransaction().containsKey(invoiceKey))
                        throw new BusinessException(
                                ValidationCode.inv_transaction_validate_not_found_check_row_has_invoice_ap,
                                1, invoiceKey);
                }
                if (!hasPositiveMovement)
                    throw new BusinessException(ValidationCode.inv_header_validate_not_found_transaction);
                BigDecimal sourceQuantity = tx.getBaseQuantity() == null
                        ? BigDecimal.ZERO : tx.getBaseQuantity();
                if (sourceQuantity.subtract(lotQuantity).abs().compareTo(new BigDecimal("0.000001")) > 0) {
                    throw new BusinessException("9003", String.format(
                            "Không thể hủy GI vì số lượng phiếu gốc không khớp tổng lot | "
                                    + "headerId=%s; transactionId=%s; item=%s; lotTổng=%s; "
                                    + "phiếuGốc=%s; chênhLệch=%s",
                            header.getId(), tx.getId(), tx.getItemCode(), lotQuantity,
                            sourceQuantity, lotQuantity.subtract(sourceQuantity)));
                }
            }
        }
        // Chạy ở cả create và approved vì phụ thuộc có thể phát sinh khi phiếu hủy chờ duyệt.
        validateDownstream(context, source);
    }

    protected void validateDownstream(RequestContext context, CancellationSourceData source) {
        downstreamGuard.validateGi(context, source);
    }

    @Override
    /* Tạo lot_transaction đảo theo từng dòng xuất gốc để giữ nguyên dấu vết lot. */
    protected void buildCreationDetails(RequestContext context, InvHeaderDTO sourceHeader,
                                        InvTransactionDTO sourceTransaction,
                                        InvHeader cancelHeader,
                                        InvTransaction cancelTransaction,
                                        DocumentResult creation) {
        for (LotTransactionDTO movement : Optional.ofNullable(sourceTransaction.getLotTransactions())
                .orElse(List.of())) {
            if (movement.getQuantity() == null || movement.getQuantity().signum() <= 0) continue;
            creation.getLotTransactions().add(LotTransaction.ofDocumentCancel(
                    context, cancelHeader, cancelTransaction, movement));
        }
    }

    @Override
    /* Cộng trả lot available, warehouse available/onHand và site available. */
    protected DocumentResult calculate(RequestContext context, CancellationSourceData source) {
        DocumentResult result = new DocumentResult();
        Map<Long, LotMasterDTO> lots = source.lotsById().values().stream()
                .collect(Collectors.toMap(LotMasterDTO::getId,
                        lot -> MapperUtils.copy(lot, new LotMasterDTO())));
        Map<String, ItemWarehouseDTO> warehouses = source.warehousesByIdentity().entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey,
                        entry -> MapperUtils.copy(entry.getValue(), new ItemWarehouseDTO())));
        Map<String, ItemSiteDTO> sites = source.sitesByIdentity().entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey,
                        entry -> MapperUtils.copy(entry.getValue(), new ItemSiteDTO())));
        for (Map.Entry<Long, List<InvTransactionDTO>> entry : source.transactionsByHeader().entrySet()) {
            InvHeaderDTO header = source.headers().get(entry.getKey());
            List<LotTransactionDTO> allMovements = new ArrayList<>();
            for (InvTransactionDTO tx : entry.getValue()) {
                for (LotTransactionDTO movement : tx.getLotTransactions()) {
                    if (movement.getQuantity() == null || movement.getQuantity().signum() <= 0) continue;
                    allMovements.add(movement);
                    BigDecimal quantity = movement.getQuantity();
                    LotMasterDTO lot = lots.get(movement.getLotId());
                    LotMasterDTO oldLot = MapperUtils.copy(lot, new LotMasterDTO());
                    lot.setAvailable(safe(lot.getAvailable()).add(quantity));
                    result.getLotHistories().add(LotHistoryDTO.buildHistory(
                            // Overload LotTransactionDTO dùng invTransactionId; overload generic
                            // kèm quantity dùng getId() và sẽ lưu nhầm ID phân bổ vào history.
                            lot, oldLot, header, movement,
                            ApplicationConstants.Command.INCREASE.name()));
                    ItemWarehouseDTO warehouse = warehouses.get(
                            CancellationSourceData.warehouseKey(movement));
                    ItemWarehouseDTO oldWarehouse = MapperUtils.copy(warehouse, new ItemWarehouseDTO());
                    warehouse.setAvailable(safe(warehouse.getAvailable()).add(quantity));
                    warehouse.setOnHand(safe(warehouse.getOnHand()).add(quantity));
                    result.getItemWarehouseHistories().add(ItemWarehouseHistoryDTO.buildHistoryCancelGI(
                            header, movement, warehouse, oldWarehouse));
                }
            }
            Map<String, List<LotTransactionDTO>> grouped = allMovements.stream().collect(
                    Collectors.groupingBy(movement -> CancellationSourceData.siteKey(
                            source.companyLevel(), movement)));
            grouped.forEach((key, movements) -> {
                ItemSiteDTO site = sites.get(key);
                if (site == null) throw new BusinessException(ValidationCode.item_site_validate_not_found);
                ItemSiteDTO old = MapperUtils.copy(site, new ItemSiteDTO());
                BigDecimal quantity = movements.stream().map(LotTransactionDTO::getQuantity)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                site.setAvailable(safe(site.getAvailable()).add(quantity));
                ItemSiteHistoryDTO history = ItemSiteHistoryDTO.buildHistoryCancelGI(header, site, old);
                history.setQuantity(quantity);
                history.setTransactionIds(movements.stream().map(LotTransactionDTO::getInvTransactionId)
                        .filter(Objects::nonNull).toList());
                result.getItemSiteHistories().add(history);
            });
        }
        result.setLotMasters(new ArrayList<>(lots.values()));
        result.setItemWarehouses(new ArrayList<>(warehouses.values()));
        result.setItemSites(new ArrayList<>(sites.values()));
        return result;
    }

    private BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    @Override
    /** Với GI_RET, sau commit mới tính lại receiving balance rồi đồng bộ ERP-GL. */
    protected void afterInventoryCommitted(RequestContext context, List<InvHeaderDTO> headers,
                                           DocumentResult result) {
        Set<String> grCodes = headers.stream().filter(header -> "GI-RET".equals(header.getTransType()))
                .map(InvHeaderDTO::getRefCode).filter(Objects::nonNull).collect(Collectors.toSet());
        if (!grCodes.isEmpty()) receivingBalanceService.syncFromGrHeaderCodes(context, grCodes);
        for (InvHeaderDTO cancelHeader : headers) {
            if (cancelHeader.getRefCode() != null) {
                try {
                    giDoReferenceService.cancelDoUsageByGi(context, cancelHeader.getRefCode());
                } catch (Exception ignored) {
                }
            }
        }
        super.afterInventoryCommitted(context, headers, result);
    }
}
