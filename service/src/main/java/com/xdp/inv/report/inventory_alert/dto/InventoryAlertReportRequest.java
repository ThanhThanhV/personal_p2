package com.xdp.inv.report.inventory_alert.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.util.List;

@Getter
@Setter
@Schema(description = "Bộ lọc báo cáo báo động tồn kho vật tư")
public class InventoryAlertReportRequest {

    @Schema(description = "Từ ngày", requiredMode = Schema.RequiredMode.REQUIRED, example = "2026-08-01")
    private LocalDate fromDate;

    @Schema(description = "Đến ngày, bao gồm toàn bộ giao dịch trong ngày",
            requiredMode = Schema.RequiredMode.REQUIRED, example = "2026-08-20")
    private LocalDate toDate;

    @Schema(description = "Danh sách ID nhà máy")
    private List<Long> siteIds;

    @Schema(description = "Danh sách mã nhà máy")
    private List<String> siteCodes;

    @Schema(description = "Danh sách ID kho")
    private List<Long> warehouseIds;

    @Schema(description = "Danh sách mã kho")
    private List<String> warehouseCodes;

    @Schema(description = "Danh sách ID hàng hóa/vật tư")
    private List<Long> itemIds;

    @Schema(description = "Danh sách mã hàng hóa/vật tư")
    private List<String> itemCodes;

    @Schema(description = "Danh sách ID nhóm hàng hóa")
    private List<Long> goodsGroupIds;

    @Schema(description = "Danh sách mã nhóm hàng hóa")
    private List<String> goodsGroupCodes;

    @Schema(description = "Danh sách đơn vị tính cơ sở")
    private List<String> units;
}
