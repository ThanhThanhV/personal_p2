package com.xdp.inv.migrate.dto.gr;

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
@Schema(description = "Request rollback phiếu nhập GR")
public class GrRollbackRequest extends MigrationCodesRequest {

    @Builder.Default
    @Schema(description = "Giữ chứng từ và đưa header về trạng thái nháp", defaultValue = "true")
    private Boolean keepDocument = true;

    @Builder.Default
    @Schema(description = "Chỉ kiểm tra ràng buộc, không ghi dữ liệu", defaultValue = "false")
    private Boolean check = false;
}
