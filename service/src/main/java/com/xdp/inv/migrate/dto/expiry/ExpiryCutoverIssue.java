package com.xdp.inv.migrate.dto.expiry;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Dòng không đủ căn cứ chuyển đổi hoặc tham chiếu header cần đối soát riêng")
public record ExpiryCutoverIssue(

        @Schema(description = "ITEM hoặc GR") String type,

        @Schema(description = "ID thuộc company hiện tại") long id,

        @Schema(description = "Mã nguyên nhân ổn định") String action,

        @Schema(description = "True nếu chặn ghi toàn batch") boolean blocking,

        @Schema(description = "Giải thích tiếng Việt, không chứa payload/SQL") String message) {
}
