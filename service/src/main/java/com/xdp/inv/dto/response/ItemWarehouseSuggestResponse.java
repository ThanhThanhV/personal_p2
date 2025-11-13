package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonRawValue;

import java.util.List;

public interface ItemWarehouseSuggestResponse {

    Long getId();

    String getPricingMethod();

    String getAccountId();

    String getCode();

    String getName();

    String getUnit();

    List<String> getExchanges();

    Double getSite();

    @JsonRawValue
    String getWarehouses();
}
