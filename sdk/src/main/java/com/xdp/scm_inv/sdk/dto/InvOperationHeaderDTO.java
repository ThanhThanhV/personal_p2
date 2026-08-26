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
@Schema(description = "Lệnh vận hành kho (Picking / Put-away List Header)")
public class InvOperationHeaderDTO extends XDPBaseDTO {

    @Schema(description = "Mã lệnh vận hành")
    String code;

    @Schema(description = "Loại lệnh vận hành (PICKING / PUTAWAY)")
    String type;

    @Schema(description = "Mã yêu cầu kho tham chiếu (refRequestCode)")
    String refRequestCode;

    @Schema(description = "Mã phiếu kho thực tế tham chiếu (refVoucherCode)")
    String refVoucherCode;

    @Schema(description = "Nhân viên kho thực hiện quét")
    String operatorBy;

}
