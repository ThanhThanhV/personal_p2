package com.xdp.inv.migrate.dto.gi;

import com.xdp.inv.migrate.dto.common.MigrationDocumentRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Data
@SuperBuilder
@NoArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(description = "Request sinh lại dữ liệu phiếu xuất GI")
public class GiRegenerateRequest extends MigrationDocumentRequest {
}
