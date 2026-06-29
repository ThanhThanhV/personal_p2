package com.xdp.scm_inv.sdk.dto.response;

import java.math.BigDecimal;

public interface QuantitySummaryResponse {

    Long getId();

    String getRefHeaderCode();

    String getRefCode();

    BigDecimal getQuantity();

    String getUnit();

    String getBaseUnit();

    BigDecimal getBaseQuantity();

}
