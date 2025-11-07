package com.xdp.scm_inv.sdk.dto;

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
    String refCode;

    String refType;

    // Type GR, GI, ADJ, TRN,...
    String type;

}
