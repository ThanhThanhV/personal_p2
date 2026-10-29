package com.xdp.scm_inv.sdk.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Chọn header hoặc dòng giao dịch nguồn; có thể trộn hai loại trong cùng request")
public class IDTypeRequest {

    @Schema(description = "ID header hoặc ID dòng nguồn theo type", example = "698983341886464",
            requiredMode = Schema.RequiredMode.REQUIRED)
    Long id;

    @Schema(description = "HEADER lấy các dòng của phiếu; TRANSACTION lấy dòng được chỉ định",
            allowableValues = {"HEADER", "TRANSACTION"}, example = "HEADER",
            requiredMode = Schema.RequiredMode.REQUIRED)
    String type;

}
