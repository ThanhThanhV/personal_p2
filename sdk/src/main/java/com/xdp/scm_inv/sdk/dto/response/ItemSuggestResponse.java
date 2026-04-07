package com.xdp.scm_inv.sdk.dto.response;

import com.xdp.lib.models.CouchDbEntity;
import org.springframework.beans.factory.annotation.Value;

import java.util.List;
import java.util.Map;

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

    @Value("#{T(com.fasterxml.jackson.databind.ObjectMapper).newInstance().readValue(target.stockUnits, T(java.util.List))}")
    List<Map<String, Object>> getStockUnits();

}
