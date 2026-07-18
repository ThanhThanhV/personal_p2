package com.xdp.inv.dto.report.projection;

import java.math.BigDecimal;

public interface WarehouseMonthlyQtyProjection {

    Long getCompanyId();

    Long getSiteId();

    String getSiteCode();

    Long getWarehouseId();

    String getWarehouseCode();

    Long getLocationId();

    String getLocationCode();

    String getLocationType();

    Long getItemId();

    String getItemCode();

    String getUnit();

    BigDecimal getImportQty();

    BigDecimal getExportQty();
}