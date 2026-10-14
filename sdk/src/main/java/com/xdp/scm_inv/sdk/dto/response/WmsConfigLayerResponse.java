package com.xdp.scm_inv.sdk.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Getter
@Setter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(name = "WmsConfigLayerResponse", description = "Tên tầng WMS, trạng thái hiện tại và các loại nghiệp vụ")
public class WmsConfigLayerResponse {

    @Schema(description = "Tên tầng nghiệp vụ bằng tiếng Việt", example = "Quản lý yêu cầu kho")
    String name;

    @Schema(description = "Tầng nghiệp vụ đang bật trong cấu hình hiệu lực hiện tại của công ty")
    boolean enabled;

    @Builder.Default
    @Schema(description = "Các loại nghiệp vụ đã triển khai thuộc tầng này; vẫn trả khi enabled=false")
    List<WmsTypeOptionResponse> types = List.of();
}
