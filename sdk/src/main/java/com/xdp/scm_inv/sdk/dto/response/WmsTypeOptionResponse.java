package com.xdp.scm_inv.sdk.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "WmsTypeOptionResponse", description = "Mã loại WMS và tên hiển thị tiếng Việt")
public class WmsTypeOptionResponse {

    @Schema(description = "Mã type nghiệp vụ dùng trên API WMS", example = "REQ-GR")
    String type;

    @Schema(description = "Tên hiển thị tiếng Việt", example = "Yêu cầu Nhập kho")
    String name;
}
