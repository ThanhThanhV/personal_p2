package com.xdp.inv.dto.response;

import java.math.BigDecimal;

/**
 * Interface cho thông tin cơ bản của lot
 */
public interface LotBasicResponse {
    Long getId();
    String getUnit();
    BigDecimal getUnitCost();
    String getName();
    String getCode();
    BigDecimal getAvailable();
}
