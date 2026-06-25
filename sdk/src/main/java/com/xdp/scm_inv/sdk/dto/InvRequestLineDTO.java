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
@Schema(description = "Chi tiết Yêu cầu Nhập/Xuất kho (Planning Request Line)")
public class InvRequestLineDTO extends XDPBaseDTO {

    @Schema(description = "Mã yêu cầu kho liên kết (requestCode)")
    String requestCode;

    @Schema(description = "Mã vật tư")
    String itemCode;

    @Schema(description = "Số lượng yêu cầu")
    Double reqQuantity;

    @Schema(description = "Số lượng đã thực xuất/nhập thực tế")
    @Builder.Default
    Double executedQuantity = 0D;

    @Schema(description = "Đơn vị tính")
    String unit;

    @Schema(description = "Mã kho yêu cầu")
    String warehouseCode;

    @Schema(description = "Mã vị trí ô kệ yêu cầu")
    String locationCode;

    @Schema(description = "Mã số lô yêu cầu")
    String lotCode;

}
