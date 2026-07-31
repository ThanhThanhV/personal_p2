package com.xdp.inv.wms.request.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Schema(description = "Yêu cầu đóng phần còn lại chưa thực hiện của REQ-GI")
public class WmsOutboundCloseRequest {

    @Schema(
            description = "Lý do đóng thiếu",
            example = "Khách hàng chấp nhận giao thiếu phần còn lại",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    String reason;
}
