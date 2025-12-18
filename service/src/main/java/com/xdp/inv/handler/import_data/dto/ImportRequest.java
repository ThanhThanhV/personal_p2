package com.xdp.inv.handler.import_data.dto;

import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.List;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ImportRequest {

    String type; // GR, GI, ADJ, TRANSFER

    List<InvHeaderDTO> headers;

}
