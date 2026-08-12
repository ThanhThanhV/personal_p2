package com.xdp.inv.dto.report.projection;

import java.math.BigDecimal;

public interface WarehouseMonthlyAmountProjection {

    Long getCompanyId();

    Long getSiteId();

    Long getWarehouseId();

    Long getLocationId();

    String getLocationType();

    Long getItemId();

    String getUnit();

    BigDecimal getImportAmount();

    BigDecimal getExportAmount();

    BigDecimal getFixedExportAmount();

}
