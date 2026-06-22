package com.xdp.inv.dto.report.projection;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

public interface WarehouseMonthlyQtyProjection {

    Long getCompanyId();

    Long getSiteId();

    Long getWarehouseId();

    Long getLocationId();

    String getLocationType();

    Long getItemId();

    String getUnit();

    BigDecimal getImportQty();

    BigDecimal getExportQty();
}