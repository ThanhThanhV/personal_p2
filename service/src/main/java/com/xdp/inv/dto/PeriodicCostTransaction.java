package com.xdp.inv.dto;

import com.xdp.inv.model.LotTransaction;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class PeriodicCostTransaction {

    private Long transactionId;

    private Long warehouseId;

    private Long lotId;

    private String description;

    private Long itemId;

    private Long siteId;

    private String unit;

    private BigDecimal quantity;

    private BigDecimal amount;

    private Instant transDate;

    private String transType;

    public PeriodicCostTransaction(
            Long transactionId,
            Long warehouseId,
            Long lotId,
            String description,
            Long itemId,
            Long siteId,
            String unit,
            Double quantity,
            BigDecimal totalAmount,
            Instant transDate,
            String type
    ) {
        this.transactionId = transactionId;
        this.description = description;
        this.itemId = itemId;
        this.siteId = siteId;
        this.warehouseId = warehouseId;
        this.lotId = lotId;
        this.unit = unit;
        this.quantity = quantity == null ? null : BigDecimal.valueOf(quantity);
        this.amount = totalAmount;
        this.transDate = transDate;
        this.transType = type;
    }

    public PeriodicCostTransaction(LotTransaction tx) {
        this.transactionId = tx.getId();
        this.warehouseId = tx.getWarehouseId();
        this.lotId = tx.getLotId();
        this.itemId = tx.getItemId();
        this.siteId = tx.getSiteId();

        this.unit = tx.getUnit();

        this.quantity = tx.getQuantity() == null
                ? BigDecimal.ZERO
                : BigDecimal.valueOf(tx.getQuantity());

        this.transDate = tx.getCreateDate();

        this.transType = tx.getRefType();

    }
}


