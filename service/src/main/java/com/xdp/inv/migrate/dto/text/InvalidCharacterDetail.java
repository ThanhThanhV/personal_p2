package com.xdp.inv.migrate.dto.text;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Value;

@Value
@Builder
@Schema(name = "InvalidCharacterDetail",
        description = "Chi tiết một Unicode control code sẽ bị loại khỏi giá trị gốc")
public class InvalidCharacterDetail {

    @Schema(description = "Vị trí theo Unicode code point trong giá trị gốc, bắt đầu từ 0", example = "3",
            minimum = "0")
    int position;

    @Schema(description = "Code point ở dạng U+XXXX", example = "U+0000")
    String codePoint;

    @Schema(description = "Tên Unicode chuẩn của ký tự", example = "NULL")
    String unicodeName;

    @Schema(description = "Nhóm ký tự điều khiển",
            allowableValues = {"NULL_BYTE", "C0_CONTROL", "DELETE_CONTROL", "C1_CONTROL"},
            example = "NULL_BYTE")
    String type;

    @Schema(description = "Biểu diễn escaped an toàn để hiển thị/log", example = "\\u0000")
    String escapedValue;

    @Schema(description = "Nguyên nhân thường gặp có thể tạo ra ký tự; đây là gợi ý chẩn đoán, không phải kết luận",
            example = "Dữ liệu nguồn/ETL hoặc import còn byte NUL")
    String possibleCause;

    @Schema(description = "Ảnh hưởng kỹ thuật có thể xảy ra", example = "Có thể gây lỗi đọc/ghi text hoặc serialize response")
    String impact;

    @Schema(description = "Hành động mà API clean sẽ thực hiện", allowableValues = {"REMOVE_CODE_POINT"},
            example = "REMOVE_CODE_POINT")
    String remediation;
}
