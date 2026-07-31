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
@Schema(description = "Yêu cầu đóng phần chưa nhận còn lại của REQ-GR")
public class WmsInboundCloseRequest {

    @Schema(
            description = "Mã lý do đóng thiếu",
            example = "SUPPLIER_SHORT_DELIVERY",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    String reasonCode;

    @Schema(
            description = "Diễn giải lý do không nhận phần còn lại",
            example = "Nhà cung cấp xác nhận không giao 2 sản phẩm còn lại",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    String reason;
}
