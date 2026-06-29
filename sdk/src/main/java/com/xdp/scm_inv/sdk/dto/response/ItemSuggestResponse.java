package com.xdp.scm_inv.sdk.dto.response;

import com.xdp.lib.models.CouchDbEntity;

import java.math.BigDecimal;
import java.util.List;

public interface ItemSuggestResponse extends CouchDbEntity {

    Long getId();

    String getPricingMethod();

    BigDecimal getLastCost();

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

    String getStockUnits();

}
