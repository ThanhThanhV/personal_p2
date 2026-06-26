package com.xdp.inv.dto;

import io.swagger.v3.oas.annotations.media.Schema;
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

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "ID đầu phiếu")
    Long headerId;

    // Ma barcode / QR
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    // Loai event
    @Schema(description = "Event loại")
    String eventType;

    @Builder.Default
    String state = ApplicationConstants.STATE.NEW.name();

    @Schema(description = "Dữ liệu bổ sung dạng Map JSON")
    Object data;

}