package com.xdp.inv.handler.sync_calculation.transfer;

import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
// import com.xdp.inv.integration.TransferSerialDispatcher;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.stereotype.Component;
// import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** Approval/calculation strategy riêng cho transaction type TRANSFER. */
@Component
public class TransferV2CalculationHandler extends TransferCalculationHandler {

//    @Autowired
//    TransferSerialDispatcher transferSerialDispatcher;

    @Override
    public String getType() {
        return ApplicationConstants.TransactionType.TRANSFER.getValue();
    }

    @Override
    public Map<String, Object> calculate(
            RequestContext context,
            Integer prevStatus,
            InvHeaderDTO header,
            boolean isThrow
    ) {
        if (context == null || header == null || header.getId() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.request_required);
        }
        validateSourceWarehouseAvailability(context, header);
        Map<String, Object> result = super.calculate(context, prevStatus, header, isThrow);
        if (!"error".equals(result.get("status"))) {
//            transferSerialDispatcher.approve(context, header.getId());
        }
        return result;
    }

    /**
     * Chặn âm bucket kho/vị trí ngay dưới cùng Redis stock locks của approval.
     * Lot availability vẫn được calculation engine kiểm tra riêng; hai phép kiểm
     * tra bảo vệ đồng thời sổ theo lot và sổ tổng hợp item_warehouse.
     */
    private void validateSourceWarehouseAvailability(
            RequestContext context,
            InvHeaderDTO header
    ) {
        List<LotTransactionDTO> lotRows = lotTransactionCustomRepo.getListBy(
                context,
                Set.of(header.getId()),
                ApplicationConstants.LotAction.TRANSFER.name(),
                Set.of(-1L));
        if (lotRows == null || lotRows.stream().anyMatch(Objects::isNull)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.lot_transaction_validate_invalid_transfer_pair);
        }
        List<LotTransactionDTO> sources = lotRows.stream()
                .filter(row -> ApplicationConstants.TransferType.SOURCE.getValue()
                        .equals(row.getRefType()))
                .toList();
        if (sources.isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_required_transaction);
        }
        if (sources.stream().anyMatch(row -> row.getSiteId() == null
                || row.getWarehouseId() == null || row.getItemId() == null
                || row.getQuantity() == null
                || row.getQuantity().compareTo(BigDecimal.ZERO) <= 0)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_transaction_validate_required_transfer_storage);
        }

        Set<Long> siteIds = sources.stream().map(LotTransactionDTO::getSiteId)
                .collect(Collectors.toSet());
        Set<Long> warehouseIds = sources.stream().map(LotTransactionDTO::getWarehouseId)
                .collect(Collectors.toSet());
        Set<Long> itemIds = sources.stream().map(LotTransactionDTO::getItemId)
                .collect(Collectors.toSet());
        Map<String, ItemWarehouseDTO> warehouses = Optional.ofNullable(itemWarehouseService
                .getItemWarehouseDTOByIdsMap(context, siteIds, warehouseIds, itemIds))
                .orElseGet(Map::of);
        Map<String, BigDecimal> requestedByBucket = sources.stream().collect(Collectors.toMap(
                CalculationBusiness::buildKeyItemWarehouseSource,
                row -> Optional.ofNullable(row.getQuantity()).orElse(BigDecimal.ZERO),
                BigDecimal::add
        ));

        for (Map.Entry<String, BigDecimal> entry : requestedByBucket.entrySet()) {
            ItemWarehouseDTO warehouse = warehouses.get(entry.getKey());
            BigDecimal available = warehouse == null || warehouse.getAvailable() == null
                    ? BigDecimal.ZERO : warehouse.getAvailable();
            if (available.compareTo(entry.getValue()) < 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough_detail,
                        entry.getKey());
            }
        }
    }
}
