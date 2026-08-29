package com.xdp.inv.migrate.dto.grpo;

import com.xdp.inv.migrate.dto.common.MigrationKeyRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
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
}
