package com.xdp.inv.dto.response;

public interface WarehouseResponse {

    Long getId();

    String getCode();

    String getName();

    String getType();

    Long getParentId();

    Long getLocationId();

    Integer getStatus();

    String getPathCode();

    String getPathName();

}
