package com.xdp.inv.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.LocalDate;
import java.util.List;

@Data
@Schema(description = "Bộ lọc dữ liệu tổng hợp kho theo tháng")
public class WarehouseMonthlySummarySearch {

    @Schema(description = "Tháng bắt đầu, truyền ngày bất kỳ trong tháng. Để trống cả hai tháng sẽ lấy kỳ gần nhất có dữ liệu", example = "2026-01-01")
    private LocalDate fromMonth;

    @Schema(description = "Tháng kết thúc, truyền ngày bất kỳ trong tháng. Chỉ truyền một đầu thì báo cáo đúng tháng đó", example = "2026-08-01")
    private LocalDate toMonth;

    private List<Long> siteIds;
    private List<Long> warehouseIds;
    private List<String> locationTypes;
    private List<Long> locationIds;
    private List<Long> itemIds;
}
