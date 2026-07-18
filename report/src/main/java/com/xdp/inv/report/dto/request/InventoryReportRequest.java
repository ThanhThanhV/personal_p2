package com.xdp.inv.report.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "InventoryReportRequest", description = "Điều kiện báo cáo nhập xuất tồn")
public class InventoryReportRequest extends BaseReportRequest {

    @Schema(
            description = "Dùng tồn chốt tháng từ warehouse_monthly_summary để giảm lượng giao dịch phải quét. "
                    + "Nếu tháng mốc chưa sẵn sàng, hệ thống tự dùng cách tính toàn bộ lịch sử",
            example = "true",
            defaultValue = "false"
    )
    Boolean useMonthlySummary;
}
