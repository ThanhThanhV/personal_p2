package com.xdp.inv.dto.response;

import java.math.BigDecimal;
import java.time.Instant;

public interface PickItem {

    Long getLotId();

    String getLotCode();

    BigDecimal getQuantity();

    BigDecimal getPick();

    String getUnit();

    String getPricingMethod();

    BigDecimal getUnitCost();

    Instant getExpiredDate();

}
