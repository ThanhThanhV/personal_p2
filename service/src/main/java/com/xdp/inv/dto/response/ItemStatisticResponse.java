package com.xdp.inv.dto.response;

public interface ItemStatisticResponse {
    Long getId();

    String getPricingMethod();

    Long getWarehouseId();

    Double getUnitCost();

    Double getAvailable();

    String getCode();

    String getName();

    String getUnit();
}
