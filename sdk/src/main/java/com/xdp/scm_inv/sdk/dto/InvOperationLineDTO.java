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
@Schema(description = "Chi tiết Lệnh vận hành kho (Picking / Put-away Line)")
public class InvOperationLineDTO extends XDPBaseDTO {

    @Schema(description = "Mã lệnh vận hành liên kết (operationCode)")
    String operationCode;

    @Schema(description = "Mã vật tư")
    String itemCode;

    @Schema(description = "Mã vị trí ô kệ nguồn (dành cho Picking)")
    String fromLocationCode;

    @Schema(description = "Mã vị trí ô kệ đích (dành cho Put-away)")
    String toLocationCode;

    @Schema(description = "Số lượng mục tiêu cần vận hành")
    Double targetQuantity;

    @Schema(description = "Số lượng thực tế nhân viên đã quét")
    @Builder.Default
    Double actualQuantity = 0D;

    @Schema(description = "Mã số lô vận hành")
    String lotCode;

}
