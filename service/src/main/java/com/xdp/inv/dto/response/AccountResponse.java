package com.xdp.inv.dto.response;


import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

public interface AccountResponse {

    Long getId();

    Long getTransactionId();

    Long getInvTransactionId();

    Long getLotTransactionId();

    String getAccounting();

    Long getCoaId();

    String getType();

    String getRefType();

    BigDecimal getAmount();

    Long getItemId();
    String getItemName();

    String getItemCode();

    Long getSobId();

    String getSegmentId();

    Long getSecondaryCostElementId();

}