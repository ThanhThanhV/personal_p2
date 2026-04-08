package com.xdp.inv.dto.report.response;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public interface InvHeaderResponse {

    Long getItemId();

    String getTransactionCode();

    String getDocumentNo();

    LocalDateTime getTransDate();

    Long getLotId();

    Long getSiteId();

    Long getWarehouseId();

    BigDecimal getQuantity();

    BigDecimal getUnitCost();

    BigDecimal getAverageCost();

    BigDecimal getTotalAmount();

    String getTransactionType();

    Boolean getCanceled();

    String getRefCode();

    String getRefType();

    String getCredit();

    String getDebit();

}
