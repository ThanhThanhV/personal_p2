package com.xdp.inv.migrate.dto.grpo;

import com.xdp.inv.migrate.dto.common.MigrationCodesRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Request thu hồi phiếu GR-PO")
public class GrPoRollbackRequest extends MigrationCodesRequest {

    @Schema(description = "Chỉ kiểm tra ràng buộc, không ghi dữ liệu", defaultValue = "false")
    private Boolean check;

    @Builder.Default
    @Schema(description = "Giữ chứng từ INV để phê duyệt lại", defaultValue = "false")
    private Boolean keepDocument = false;
}
