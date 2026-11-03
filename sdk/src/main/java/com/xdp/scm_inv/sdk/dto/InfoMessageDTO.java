package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Một lỗi nhập liệu đã dịch theo ngôn ngữ yêu cầu; được nhóm bằng checkId của dòng nguồn.")
public class InfoMessageDTO {

    @Schema(description = "Trường UI cần hiển thị lỗi; lỗi trùng hàng tại kho/vị trí dùng item.", example = "item")
    String field;

    @Schema(description = "Thông báo thân thiện đã được dịch; không chứa SQL, stack trace hoặc tên constraint.",
            example = "Hàng hóa ITEM-001 bị trùng tại nhà máy NM01, kho KHO01, vị trí LOC-01.")
    String message;

}
