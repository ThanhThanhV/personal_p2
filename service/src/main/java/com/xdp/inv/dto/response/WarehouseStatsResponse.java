/*
package com.xdp.inv.dto.response;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.time.Instant;
import java.util.List;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WarehouseStatsResponse {
    @Schema(description = "ID nhà máy / chi nhánh")
    private Long siteId;
    @Schema(description = "ID kho hàng")
    private Long warehouseId;
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    private String period;

    */
/*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*//*

    @Schema(description = "From ngày")
    Instant fromDate;

    */
/*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*//*

    @Schema(description = "To ngày")
    Instant toDate;

    @Schema(description = "Summary")
    private WarehouseSummaryResponse summary;
    @Schema(description = "Transaction stats")
    private List<WarehouseTransactionStatsResponse> transactionStats;

    // Cumulative data
    @Schema(description = "Cumulative summary")
    private WarehouseSummaryResponse cumulativeSummary;
    @Schema(description = "Cumulative metrics")
    private List<WarehouseMetricsResponse> cumulativeMetrics;

    */
/*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*//*

    @Schema(description = "Generated at")
    Instant generatedAt;

}
*/
