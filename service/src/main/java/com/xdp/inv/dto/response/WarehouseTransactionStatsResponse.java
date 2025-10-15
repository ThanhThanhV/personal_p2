package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WarehouseTransactionStatsResponse {
    private Long itemId;
    private String itemCode;
    private String transactionType;
    private Double totalQuantity;
    private BigDecimal totalAmount;
    private Long transactionCount;
}
