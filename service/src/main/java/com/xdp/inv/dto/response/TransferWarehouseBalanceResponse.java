package com.xdp.inv.dto.response;

import java.math.BigDecimal;

/** Aggregate projection của item_warehouse tại đúng nguồn điều chuyển. */
public interface TransferWarehouseBalanceResponse {

    BigDecimal getOnHand();

    BigDecimal getAllocated();

    BigDecimal getAllocatedSo();

    BigDecimal getAllocatedGi();

    BigDecimal getAvailable();
}
