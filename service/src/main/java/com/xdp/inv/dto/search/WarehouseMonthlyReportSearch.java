package com.xdp.inv.dto.search;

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
                    + "Mặc định MONTH,SITE,WAREHOUSE,ITEM; đơn vị tính luôn được tách riêng.",
            example = "[\"MONTH\",\"SITE\",\"WAREHOUSE\",\"ITEM\"]"
    )
    private List<String> groupBy;
}
