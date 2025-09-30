package com.xdp.inv.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WarehouseSummaryResponse {
    private Double totalQuantity;
    private BigDecimal totalAmount;
    private Long totalTransactions;
    private Map<String, Long> transactionTypeCounts;
    private String period;
}
