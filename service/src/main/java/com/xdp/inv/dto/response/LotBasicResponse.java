package com.xdp.inv.dto.response;

/**
 * Interface cho thông tin cơ bản của lot
 */
public interface LotBasicResponse {
    Long getId();
    String getName();
    String getCode();
    Double getAvailable();
}
