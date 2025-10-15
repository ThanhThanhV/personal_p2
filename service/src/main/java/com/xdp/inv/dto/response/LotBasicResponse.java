package com.xdp.inv.dto.response;

/**
 * Interface cho thông tin cơ bản của lot
 */
public interface LotBasicResponse {
    Long getId();
    String getUnit();
    Double getUnitCost();
    String getName();
    String getCode();
    Double getAvailable();
}
