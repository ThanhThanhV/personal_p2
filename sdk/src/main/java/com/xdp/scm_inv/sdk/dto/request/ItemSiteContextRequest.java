package com.xdp.scm_inv.sdk.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ItemSiteContextRequest {

    private Long companyId;

    private Map<String, Object> data;

}
