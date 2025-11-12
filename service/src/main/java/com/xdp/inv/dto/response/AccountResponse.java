package com.xdp.inv.dto.response;


public interface AccountResponse {

    Long getId();

    Long getTransactionId();

    String getAccounting();

    Long getCoaId();

    String getType();

    Double getAmount();

    Long getItemId();
    String getItemName();

    String getItemCode();

    Long getSobId();
}