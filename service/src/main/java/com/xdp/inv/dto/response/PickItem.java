package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

public interface PickItem {

    Long getLotId();

    String getLotCode();

    Double getQuantity();

    Double getPick();

    String getUnit();

    String getPricingMethod();

    Double getUnitCost();

    Instant getExpiredDate();

}
