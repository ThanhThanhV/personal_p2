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
@Schema(description = "Thông tin xác thực dùng riêng cho các API migration có khả năng thay đổi dữ liệu")
public abstract class MigrationKeyRequest {

    @Schema(description = "Khóa bảo mật migration. Có thể truyền tại body hoặc query parameter key; "
            + "nếu có cả hai thì giá trị trong body được ưu tiên",
            example = "<migration-key>")
    private String key;
}
