package com.xdp.inv.migrate.dto.gi;

import com.xdp.inv.migrate.dto.common.MigrationDocumentRequest;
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
@Schema(description = "Request rollback lịch sử phiếu xuất GI")
public class GiRollbackRequest extends MigrationDocumentRequest {

    @Builder.Default
    @Schema(description = "Chỉ kiểm tra, không rollback", defaultValue = "false")
    private Boolean check = false;

    @Builder.Default
    @Schema(description = "Giữ chứng từ để phê duyệt lại", defaultValue = "true")
    private Boolean keepDocument = true;
}
