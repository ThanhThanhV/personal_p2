package com.xdp.inv.wms.request.dto;

import com.xdp.scm_inv.sdk.dto.InvRequestHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvRequestLineDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Detailed WMS planning request payload containing header and lines")
public class WmsRequestDetailDTO {

    @Schema(description = "Planning request header details")
    private InvRequestHeaderDTO header;

    @Schema(description = "List of planning request lines")
    private List<InvRequestLineDTO> lines;
}
