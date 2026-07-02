package com.xdp.inv.dto.report.response;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public interface InvHeaderResponse {

    String getItemCode();

    String getTransactionCode();

    String getDocumentNo();

    LocalDateTime getTransDate();

    String getLotCode();

    String getSiteCode();

    String getWarehouseCode();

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
