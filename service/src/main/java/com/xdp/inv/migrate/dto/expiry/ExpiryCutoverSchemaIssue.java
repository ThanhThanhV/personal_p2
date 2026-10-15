package com.xdp.inv.migrate.dto.expiry;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Chẩn đoán schema HSD; tên bảng/cột đều thuộc danh sách cố định của migration")
public record ExpiryCutoverSchemaIssue(

        @Schema(description = "Tên bảng") String table,

        @Schema(description = "Tên cột/index, hoặc rỗng nếu lỗi ở cấp bảng") String object,

        @Schema(description = "Mã nguyên nhân ổn định") String action,

        @Schema(description = "True nếu API có thể bổ sung an toàn; false thì cần đối soát/DDL riêng") boolean repairable,

        @Schema(description = "Giải thích lỗi và hướng xử lý") String message) {
}
