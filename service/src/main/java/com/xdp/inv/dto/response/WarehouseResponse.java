package com.xdp.inv.dto.response;

public interface WarehouseResponse {

    Long getId();

    String getCode();

    String getName();

    Long getSiteId();

    String getSiteCode();

    String getSiteName();

    String getType();

    Long getParentId();

    Long getLocationId();

    Integer getStatus();

    String getPathCode();

    String getPathName();

}
