package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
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

    Double getAvailable();

    @JsonRawValue
    String getWarehouses();

    @JsonRawValue
    String getLocations();

}
