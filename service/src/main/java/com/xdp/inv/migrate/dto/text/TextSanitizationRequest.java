package com.xdp.inv.migrate.dto.text;

import com.xdp.inv.migrate.dto.common.MigrationKeyRequest;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

@Data
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = true)
@Schema(name = "TextSanitizationRequest",
        description = "Yêu cầu quét hoặc làm sạch ký tự điều khiển không hợp lệ. Bảng phải có id, company_id; "
                + "chỉ nhận tối đa 20 cột text/varchar/char và luôn giới hạn theo tenant cid.")
public class TextSanitizationRequest extends MigrationKeyRequest {

    @Schema(description = "Tên base table trong DB_SCHEMA, chỉ gồm chữ thường, số và dấu gạch dưới",
            example = "item", pattern = "^[a-z][a-z0-9_]*$", requiredMode = Schema.RequiredMode.REQUIRED)
    private String tableName;

    @Schema(description = "Danh sách 1-20 cột text/varchar/char cần quét hoặc làm sạch; không nhận id/company_id",
            example = "[\"name\", \"description\"]",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private List<String> columns;

    @Schema(description = "Danh sách tối đa 500 ID. Scan có thể bỏ trống để quét theo cursor; clean bắt buộc có ID",
            example = "[10001, 10002]")
    @Builder.Default
    private Set<Long> ids = new LinkedHashSet<>();

    @Schema(description = "Cursor keyset chỉ lấy id lớn hơn giá trị này. Dùng nextAfterId của response cho trang kế tiếp; "
            + "không dùng cho clean", example = "10000", minimum = "0")
    private Long afterId;

    @Schema(description = "Số dòng tối đa đọc trong một trang scan; bỏ trống dùng mặc định 100. Không dùng cho clean",
            example = "100", defaultValue = "100", minimum = "1", maximum = "200")
    private Integer limit;
}
