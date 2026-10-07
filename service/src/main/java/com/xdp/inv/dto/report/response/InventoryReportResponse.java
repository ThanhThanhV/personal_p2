package com.xdp.inv.dto.report.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.util.List;

/**
 * Shared with inventory-report-by-site; keep when removing deprecated report components.
 */
@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InventoryReportResponse {

    private String transactionType; // loại giao dịch: nhập, xuất, điều chuyển, tách, gộp
    private String numberType; // loại số
    @Schema(description = "Nhà máy tên")
    private String siteName;
    @Schema(description = "Kho tên")
    private String warehouseName;
    @Schema(description = "Kho id")
    private Long warehouseId;
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;
    @Schema(description = "Tên vật tư / hàng hóa")
    private String itemName;
    private String itemGroup; // nhóm hàng
    private String itemType; // loại hàng
    @Schema(description = "Unit tên")
    private String unitName;
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    private String period;
    private BigDecimal itemTypeTotalValue; // tổng giá trị của loại hàng (tính theo đơn giá)
    private Boolean canceled; // giao dịch đã bị hủy
    @Schema(description = "Mã tham chiếu")
    private String refCode;
    @Schema(description = "Loại tham chiếu")
    private String refType;

    @Schema(description = "Danh sách kho con (chỉ có khi báo cáo theo site)")
    private List<InventoryReportResponse> warehouses;

}
