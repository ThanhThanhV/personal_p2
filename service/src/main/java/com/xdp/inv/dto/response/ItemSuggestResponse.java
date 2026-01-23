package com.xdp.inv.dto.response;

import com.xdp.lib.models.CouchDbEntity;

import java.util.List;

public interface ItemSuggestResponse extends CouchDbEntity {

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
    Integer getStatus();



}
