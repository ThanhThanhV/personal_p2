package com.xdp.inv.migrate.dto.transfer;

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
@Schema(description = "Request rollback phiếu điều chuyển TRANSFER đã phê duyệt")
public class TransferRollbackRequest extends MigrationCodesRequest {

    @Builder.Default
    @Schema(description = "Giữ chứng từ để phê duyệt lại", defaultValue = "true")
    private Boolean keepDocument = true;

    @Builder.Default
    @Schema(description = "Chỉ kiểm tra phạm vi ảnh hưởng", defaultValue = "false")
    private Boolean check = false;
}
