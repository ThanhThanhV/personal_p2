package com.xdp.inv.dto.response;

import java.util.List;

public interface ItemSuggestResponse {
    Long getId();

    String getPricingMethod();

    String getCode();

    String getName();

    String getUnit();

    List<String> getExchanges();
}
