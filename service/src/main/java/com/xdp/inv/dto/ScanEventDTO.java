package com.xdp.inv.dto;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PROTECTED)
public class ScanEventDTO extends XDPBaseDTO {

    Long id;

    Long headerId;

    // Ma barcode / QR
    String code;

    // Loai event
    String eventType;

    @Builder.Default
    String state = ApplicationConstants.STATE.NEW.name();

    Object data;

}
