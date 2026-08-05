package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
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
    @Schema(description = "Tổng số lượng")
    private BigDecimal totalQuantity;
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    private BigDecimal totalAmount;
    @Schema(description = "Tổng transactions")
    private Long totalTransactions;
    @Schema(description = "Transaction loại counts")
    private Map<String, Long> transactionTypeCounts;
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    private String period;
}
