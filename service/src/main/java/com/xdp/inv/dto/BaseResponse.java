package com.xdp.inv.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;

public interface BaseResponse {

    Long getId();

    Long getCompanyId();

    String getCode();

    String getName();

    Integer getStatus();

    Map<String, Object> getConfig();

}
