package com.xdp.inv.migrate.dto.common;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

/** Base request cho các thao tác migration cần khóa bảo mật. */
@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
public abstract class MigrationKeyRequest {

    @Schema(description = "Khóa bảo mật xác thực quyền", requiredMode = Schema.RequiredMode.REQUIRED,
            example = "vip.hieuboy")
    private String key;
}
