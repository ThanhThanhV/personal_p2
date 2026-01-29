package com.xdp.scm_inv.sdk.dto.response;

public interface QuantitySummaryResponse {

    Long getId();

    String getRefHeaderCode();

    String getRefCode();

    Double getQuantity();

    String getUnit();

    String getBaseUnit();

    Double getBaseQuantity();

}
