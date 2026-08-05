package com.xdp.inv.dto.response;

import java.math.BigDecimal;

/**
 * Interface cho thống kê lot theo warehouse
 */
public interface LotWarehouseStatistic {
    Long getItemId();

    String getPricingMethod();

    String getUnit();

    String getType();

    Long getItemCode();

    Long getSiteId();

    Long getWarehouseId();

    Long getLocationId();
    String getLocationPath();
    String getLocationType();

    BigDecimal getAvailable();

    String getTransType();
    
    BigDecimal getUnitCost();
}
