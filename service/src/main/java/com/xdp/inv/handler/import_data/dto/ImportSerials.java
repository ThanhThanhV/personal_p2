package com.xdp.inv.handler.import_data.dto;

import com.xdp.scm_inv.sdk.dto.SerialDTO;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.util.List;

@Getter
@Setter
@NoArgsConstructor
public class ImportSerials {

    Long headerId;

    List<SerialDTO> serials;
}
