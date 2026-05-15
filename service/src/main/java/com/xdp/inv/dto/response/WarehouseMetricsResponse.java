package com.xdp.inv.dto.response;

// import com.fasterxml.jackson.annotation.JsonFormat;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class WarehouseMetricsResponse {
    private Long id;
    private Long siteId;
    private Long warehouseId;
    private Long itemId;
    private String period;

    /**
     * Transaction types:
     * GI - Goods Issues
     * GR - Goods Receiver
     * TI - Transfer In
     * TO - Transfer Out
     * ADJ - Adjustment
     * CYC - Cycle Count
     */
    private String type;

    /**
     * Scope types:
     * PTD - Period-to-Instant
     * YTD - Year-to-Instant
     * MTD - Month-to-Instant
     * QTD - Quarter-to-Instant
     */
    private String scope;

    private Double quantity;
    private Double cost;

    // Additional metrics
    private Long transactionCount;
    private String unit;
    private String description;

    // Audit fields
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant createDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant modifiedDate;

    private Integer status;
    private Long companyId;
    private String createBy;
    private String updateBy;
}
