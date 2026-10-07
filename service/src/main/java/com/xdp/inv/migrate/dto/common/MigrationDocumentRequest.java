package com.xdp.inv.migrate.dto.common;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

/** Base request cho thao tác migration trên một mã phiếu. */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public abstract class MigrationDocumentRequest extends MigrationKeyRequest {

    @Schema(description = "Mã phiếu cần xử lý", requiredMode = Schema.RequiredMode.REQUIRED)
    private String code;
}
