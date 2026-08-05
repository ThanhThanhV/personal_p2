package com.xdp.inv.dto.response;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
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
public class WarehouseMetricsResponse {
    @Schema(description = "Mã định danh (ID)")
    private Long id;
    @Schema(description = "ID nhà máy / chi nhánh")
    private Long siteId;
    @Schema(description = "ID kho hàng")
    private Long warehouseId;
    @Schema(description = "ID vật tư / hàng hóa")
    private Long itemId;
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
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
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    private String type;

    /**
     * Scope types:
     * PTD - Period-to-Instant
     * YTD - Year-to-Instant
     * MTD - Month-to-Instant
     * QTD - Quarter-to-Instant
     */
    @Schema(description = "Scope")
    private String scope;

    @Schema(description = "Số lượng giao dịch")
    private BigDecimal quantity;
    @Schema(description = "Giá vốn")
    private BigDecimal cost;

    // Additional metrics
    @Schema(description = "Transaction count")
    private Long transactionCount;
    @Schema(description = "Đơn vị tính giao dịch")
    private String unit;
    @Schema(description = "Mô tả / Ghi chú")
    private String description;

    // Audit fields
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày tạo bản ghi")
    Instant createDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày cập nhật bản ghi")
    Instant modifiedDate;

    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    private Integer status;
    @Schema(description = "ID công ty / Tenant ID")
    private Long companyId;
    @Schema(description = "Người tạo bản ghi")
    private String createBy;
    @Schema(description = "Người cập nhật bản ghi")
    private String updateBy;
}
