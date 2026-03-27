package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonRawValue;

import java.util.List;

public interface ItemWarehouseSuggestResponse {

    Long getId();

    String getPricingMethod();

    String getAccountId();

    String getRevenueAccount();
    String getCogsAccount();

    String getGoodsGroupCode();

    String getCode();

    String getName();

    String getUnit();

    List<String> getExchanges();

    Double getMinOnHand();

    Double getMaxOnHand();

    Double getSite();

    @JsonRawValue
    String getWarehouses();

    @JsonRawValue
    String getLocations();

}
