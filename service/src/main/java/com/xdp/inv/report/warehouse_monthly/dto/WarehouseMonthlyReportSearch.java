package com.xdp.inv.report.warehouse_monthly.dto;

import com.xdp.inv.dto.search.WarehouseMonthlySummarySearch;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@Schema(description = "Bộ lọc và chiều tổng hợp báo cáo nhập-xuất-tồn theo tháng")
public class WarehouseMonthlyReportSearch extends WarehouseMonthlySummarySearch {

    @Schema(
            description = "Các chiều nhóm: MONTH, SITE, WAREHOUSE, LOCATION, ITEM. "
                    + "Mặc định SITE,WAREHOUSE,ITEM và cộng toàn khoảng tháng; thêm MONTH khi cần tách từng tháng. "
                    + "Đơn vị tính luôn được tách riêng.",
            example = "[\"SITE\",\"WAREHOUSE\",\"ITEM\"]"
    )
    private List<String> groupBy;
}
