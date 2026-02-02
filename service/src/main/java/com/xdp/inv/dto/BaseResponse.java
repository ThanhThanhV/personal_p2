package com.xdp.inv.dto;

import java.util.Map;

public interface BaseResponse {

    Long getId();

    Long getCompanyId();

    String getCode();

    String getName();

    Integer getStatus();

    Map<String, Object> getConfig();

}
