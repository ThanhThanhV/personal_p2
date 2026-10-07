package com.xdp.scm_inv.sdk.dto;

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
// Mapping loai giao dich
public class TransactionTypeMappingDTO extends XDPBaseDTO {
    // Ma cua cac giao dich
    @Schema(description = "Mã tham chiếu")
    String refCode;

    @Schema(description = "Loại tham chiếu")
    String refType;

    // Type GR, GI, ADJ, TRANSFER,...
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

}
