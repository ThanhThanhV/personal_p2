package com.xdp.inv.dto.response;

import java.math.BigDecimal;

public interface ItemStatisticResponse {
    Long getId();

    String getPricingMethod();

    String getWarehouseCode();

    BigDecimal getUnitCost();

    BigDecimal getAvailable();

    String getCode();

    String getName();

    String getUnit();
}
