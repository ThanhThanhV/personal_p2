package com.xdp.inv.report.slow_moving.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.time.LocalDate;
import java.util.List;

@Getter
@Setter
@Schema(description = "Bộ lọc báo cáo hàng hóa, vật tư chậm luân chuyển")
public class SlowMovingItemsRequest {

    @Schema(
        description = "Ngày chốt tồn, bao gồm toàn bộ giao dịch trong ngày",
        requiredMode = Schema.RequiredMode.REQUIRED)
    private LocalDate toDate;

    @Schema(description = "Số ngày tối thiểu không có xuất kho", example = "90")
    private Integer days = 90;

    @Schema(description = "Lọc theo hàng hóa")
    private List<Long> itemIds;

    @Schema(description = "Lọc theo đơn vị tính")
    private List<String> units;
}
