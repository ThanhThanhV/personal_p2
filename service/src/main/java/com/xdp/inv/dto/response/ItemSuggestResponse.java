package com.xdp.inv.dto.response;

import java.util.List;

public interface ItemSuggestResponse {

    Long getId();
    String getPricingMethod();
    Double getLastCost();
    String getAccountId();
    String getRevenueAccount();
    String getCogsAccount();

    String getCode();
    String getName();
    String getUnit();
    String getItemType();
    String getGoodsGroupCode();
    List<String> getExchanges();



}
