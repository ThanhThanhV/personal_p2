package com.xdp.inv.dto.report.projection;

import java.math.BigDecimal;

public interface WarehouseMonthlyAmountProjection {

    Long getCompanyId();

    @Deprecated
    Long getSiteId();

    String getSiteCode();

    @Deprecated
    Long getWarehouseId();

    String getWarehouseCode();

    @Deprecated
    Long getLocationId();

    String getLocationCode();

    String getLocationType();

    @Deprecated
    Long getItemId();

    String getItemCode();

    String getUnit();

    BigDecimal getImportAmount();

    BigDecimal getExportAmount();

}