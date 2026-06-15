package com.xdp.inv.dto;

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

    private Long itemId;

    private Long siteId;

    private String unit;

    private BigDecimal quantity;

    private BigDecimal amount;

    private Instant transDate;

    private String transType;

    public PeriodicCostTransaction(
            Long itemId,
            Long siteId,
            String unit,
            Double quantity,
            BigDecimal totalAmount,
            Instant transDate,
            String type
    ) {
        this.itemId = itemId;
        this.siteId = siteId;
        this.unit = unit;
        this.quantity = quantity == null ? null : BigDecimal.valueOf(quantity);
        this.amount = totalAmount;
        this.transDate = transDate;
        this.transType = type;
    }
}


