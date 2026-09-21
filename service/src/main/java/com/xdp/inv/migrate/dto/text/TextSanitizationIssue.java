package com.xdp.inv.migrate.dto.text;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Value;

import java.util.List;

@Value
@Builder
@Schema(name = "TextSanitizationIssue",
        description = "Preview một ô dữ liệu chứa Unicode control code không hợp lệ")
public class TextSanitizationIssue {

    @Schema(description = "ID bản ghi", example = "10001")
    Long id;

    @Schema(description = "Tên cột phát hiện lỗi", example = "name")
    String column;

    @Schema(description = "Độ dài giá trị gốc tính theo Unicode code point", example = "10", minimum = "0")
    Integer originalLength;

    @Schema(description = "Độ dài sau khi loại control code, tính theo Unicode code point", example = "9", minimum = "0")
    Integer sanitizedLength;

    @Schema(description = "Giá trị gốc trong DB; control code được biểu diễn \\uXXXX để response JSON an toàn",
            example = "Sản\\u0000 phẩm")
    String originalValueEscaped;

    @Schema(description = "Preview giá trị mới sẽ được ghi nếu clean thành công", example = "Sản phẩm")
    String sanitizedValue;

    @Schema(description = "True nếu hai giá trị preview đã bị rút gọn ở 500 code point; clean vẫn dùng toàn bộ giá trị DB",
            example = "false")
    boolean valueTruncated;

    @Schema(description = "Tóm tắt lý do giá trị được coi là không hợp lệ",
            example = "Giá trị chứa Unicode control code không thuộc TAB/LF/CR và có thể làm lỗi text/serialization.")
    String reason;

    @Schema(description = "Danh sách loại code point không hợp lệ, đã loại trùng", example = "[\"U+0000\", \"U+0081\"]")
    List<String> invalidCodePoints;

    @Schema(description = "Tối đa 20 lần xuất hiện ký tự lỗi kèm vị trí và nguyên nhân có thể xảy ra")
    List<InvalidCharacterDetail> invalidCharacters;

    @Schema(description = "True nếu ô có hơn 20 lần xuất hiện và invalidCharacters chỉ trả 20 phần tử đầu",
            example = "false")
    boolean invalidCharactersTruncated;
}
