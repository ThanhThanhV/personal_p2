package com.xdp.inv.migrate.dto.text;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Các cột có thể chọn trên UI text sanitizer của một bảng")
public class TextSanitizationTableColumns {

    @Schema(description = "Tên bảng vật lý trong DB_SCHEMA", example = "item")
    private String tableName;

    @Schema(description = "Các cột text/varchar/char theo thứ tự trong DB, không gồm audit, id, company_id; "
            + "dùng trực tiếp làm columns của scan/clean, tối đa 20 cột mỗi request",
            example = "[\"code\",\"name\",\"description\"]")
    private List<String> columns;
}
