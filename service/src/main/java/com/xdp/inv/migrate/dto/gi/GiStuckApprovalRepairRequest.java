package com.xdp.inv.migrate.dto.gi;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(description = "Kiểm tra hoặc khôi phục các phiếu GI đã duyệt nhầm nhánh WMS, còn giữ tồn mà chưa ghi sổ")
public record GiStuckApprovalRepairRequest(
        @Schema(description = "Khóa vận hành migration theo chính sách hiện hành", requiredMode = Schema.RequiredMode.REQUIRED,
                example = "<migration-key>")
        String key,
        @Schema(description = "Danh sách 1–100 ID GI dương, không trùng; xử lý tuần tự từng phiếu",
                requiredMode = Schema.RequiredMode.REQUIRED, example = "[687395973822208]")
        List<Long> headerIds,
        @Schema(description = "true: chỉ kiểm tra điều kiện, không ghi dữ liệu; false: khôi phục các phiếu đủ điều kiện",
                requiredMode = Schema.RequiredMode.REQUIRED, example = "true")
        Boolean checkOnly
) {
}
