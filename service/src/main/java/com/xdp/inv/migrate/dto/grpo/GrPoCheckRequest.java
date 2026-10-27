package com.xdp.inv.migrate.dto.grpo;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Request kiểm tra GR-PO trước đồng bộ")
public class GrPoCheckRequest {

    @Schema(description = "Danh sách mã phiếu cần kiểm tra")
    private List<String> codes;

    @Schema(description = "Hiển thị chi tiết sử dụng dòng hàng/lô hàng", defaultValue = "false")
    private Boolean showUsed;

    @Schema(description = "Danh sách mã phiếu bỏ qua")
    private List<String> ignoreCodes;

    @Builder.Default
    @Schema(description = "Kiểm tra GR-PO tự động theo chế độ giữ NSX/HSD lịch sử, "
            + "tương ứng tùy chọn của sync", defaultValue = "true")
    private Boolean preserveHistoricalExpiry = true;
}
