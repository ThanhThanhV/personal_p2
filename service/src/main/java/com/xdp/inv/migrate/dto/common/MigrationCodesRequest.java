package com.xdp.inv.migrate.dto.common;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;

/** Base request cho thao tác migration trên danh sách mã phiếu. */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
public abstract class MigrationCodesRequest extends MigrationKeyRequest {

    @Schema(description = "Danh sách mã phiếu cần xử lý", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<String> codes;
}
