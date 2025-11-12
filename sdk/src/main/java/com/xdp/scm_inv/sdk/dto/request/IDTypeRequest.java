package com.xdp.scm_inv.sdk.dto.request;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class IDTypeRequest {

    Long id;

    String type; // HEADER/TRANSACTION

}
