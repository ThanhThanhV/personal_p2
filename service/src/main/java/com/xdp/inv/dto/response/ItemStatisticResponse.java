package com.xdp.inv.dto.response;

public interface ItemStatisticResponse {
    Long getId();

    String getPricingMethod();

    String getWarehouseCode();

    Double getUnitCost();

    Double getAvailable();

    String getCode();

    String getName();

    String getUnit();
}
