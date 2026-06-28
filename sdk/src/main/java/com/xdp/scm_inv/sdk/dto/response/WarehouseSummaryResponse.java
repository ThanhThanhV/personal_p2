package com.xdp.scm_inv.sdk.dto.response;

import java.math.BigDecimal;

public interface WarehouseSummaryResponse {

    String getSiteCode();

    String getSiteName();

    String getItemCode();

    String getItemName();

    String getUnit();

    String getMonth();

    BigDecimal getQuantity();

    BigDecimal getImportQuantity();

    BigDecimal getExportQuantity();

    BigDecimal getInitialQuantity();

}
