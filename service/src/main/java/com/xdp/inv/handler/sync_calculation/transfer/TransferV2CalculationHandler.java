package com.xdp.inv.handler.sync_calculation.transfer;

import com.xdp.inv.handler.sync_calculation.common.CalculationBusiness;
import com.xdp.inv.integration.TransferSerialDispatcher;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.springframework.stereotype.Component;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/** Approval/calculation strategy riêng cho transaction type TRANSFER. */
@Component
public class TransferV2CalculationHandler extends TransferCalculationHandler {

    @Autowired
    TransferSerialDispatcher transferSerialDispatcher;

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
        validateSourceWarehouseAvailability(context, header);
        Map<String, Object> result = super.calculate(context, prevStatus, header, isThrow);
        if (!"error".equals(result.get("status"))) {
            transferSerialDispatcher.approve(context, header.getId());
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
        List<LotTransactionDTO> sources = lotTransactionCustomRepo.getListBy(
                        context,
                        Set.of(header.getId()),
                        ApplicationConstants.LotAction.TRANSFER.name(),
                        Set.of(-1L)
                ).stream()
                .filter(row -> ApplicationConstants.TransferType.SOURCE.getValue()
                        .equals(row.getRefType()))
                .toList();
        if (sources.isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_required_transaction);
        }

        Set<Long> siteIds = sources.stream().map(LotTransactionDTO::getSiteId)
                .collect(Collectors.toSet());
        Set<Long> warehouseIds = sources.stream().map(LotTransactionDTO::getWarehouseId)
                .collect(Collectors.toSet());
        Set<Long> itemIds = sources.stream().map(LotTransactionDTO::getItemId)
                .collect(Collectors.toSet());
        Map<String, ItemWarehouseDTO> warehouses = itemWarehouseService
                .getItemWarehouseDTOByIdsMap(context, siteIds, warehouseIds, itemIds);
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
