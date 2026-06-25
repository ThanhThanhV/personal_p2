package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
@Schema(description = "Yêu cầu Nhập/Xuất kho (Planning Request Header)")
public class InvRequestHeaderDTO extends XDPBaseDTO {

    @Schema(description = "Mã yêu cầu kho")
    String code;

    @Schema(description = "Loại yêu cầu (REQ-GR / REQ-GI)")
    String type;

    @Schema(description = "Nguồn yêu cầu (SO, PO, TRANSFER_REQ...)")
    String refType;

    @Schema(description = "Mã đơn hàng/chứng từ gốc")
    String refCode;

}
