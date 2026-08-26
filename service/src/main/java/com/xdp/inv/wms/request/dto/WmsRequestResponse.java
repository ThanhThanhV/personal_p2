package com.xdp.inv.wms.request.dto;

import com.xdp.inv.dto.response.BaseResponse;
import com.xdp.scm_inv.sdk.dto.response.InfoResponse;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
public class WmsRequestResponse extends BaseResponse<WmsRequestHeaderDTO, InfoResponse> {
}
