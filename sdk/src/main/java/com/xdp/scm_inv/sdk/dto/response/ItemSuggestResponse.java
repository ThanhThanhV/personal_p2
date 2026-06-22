package com.xdp.scm_inv.sdk.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.lib.models.CouchDbEntity;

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

    String getStockUnits();

}
