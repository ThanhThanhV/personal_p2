package com.xdp.inv.dto.response;


import java.math.BigDecimal;

public interface AccountResponse {

    Long getId();

    Long getTransactionId();

    Long getInvTransactionId();

    String getAccounting();

    Long getCoaId();

    String getType();

    BigDecimal getAmount();

    Long getItemId();
    String getItemName();

    String getItemCode();

    Long getSobId();

    String getSegmentId();

}