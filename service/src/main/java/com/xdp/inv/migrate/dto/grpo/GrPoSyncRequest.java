package com.xdp.inv.migrate.dto.grpo;

import com.xdp.inv.migrate.dto.common.MigrationKeyRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Request đồng bộ chứng từ GR-PO")
public class GrPoSyncRequest extends MigrationKeyRequest {

    @Schema(description = "Danh sách mã phiếu cần đồng bộ; trống nghĩa là tự quét")
    private List<String> codes;

    @Schema(description = "Danh sách mã phiếu bỏ qua")
    private List<String> ignoreCodes;

    @Schema(description = "Chạy đồng bộ dưới background", defaultValue = "false")
    private Boolean async;

    @Builder.Default
    @Schema(description = "Replay GR-PO tự động đã duyệt: giữ NSX/HSD lịch sử và snapshot nguồn, "
            + "không áp lại cấu hình HSD Item hiện tại; không áp dụng nhánh tạo nháp", defaultValue = "true")
    private Boolean preserveHistoricalExpiry = true;
}
