package com.xdp.scm_inv.sdk.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class IDTypeRequest {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    String type; // HEADER/TRANSACTION

}
