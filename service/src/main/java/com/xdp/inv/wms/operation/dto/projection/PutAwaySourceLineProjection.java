package com.xdp.inv.wms.operation.dto.projection;

import java.math.BigDecimal;

/**
 * Dữ liệu giao dịch GR dùng làm nguồn cho tác vụ cất hàng.
 */
public interface PutAwaySourceLineProjection {

    Long getId();

    Long getHeaderId();

    String getHeaderCode();

    Long getItemId();

    String getItemCode();

    String getItemName();

    Long getSiteId();

    String getSiteCode();

    Long getWarehouseId();

    String getWarehouseCode();

    Long getLocationId();

    String getLocationCode();

    Long getLotId();

    String getLotCode();

    BigDecimal getQuantity();

    String getUnit();
}
