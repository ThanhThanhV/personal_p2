package com.xdp.inv.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class QrFieldConfigDTO {

    @Schema(description = "Mã trường dữ liệu")
    String key;

    @Schema(description = "Tên hiển thị")
    String label;

    @Schema(description = "Trạng thái bật/tắt đưa vào QR")
    Boolean enabled;

    @Schema(description = "Thứ tự sắp xếp chuỗi QR")
    Integer order;
}