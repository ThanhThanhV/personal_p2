package com.xdp.scm_inv.sdk.dto.response;

public interface WarehouseSummaryResponse {

    Long getSiteId();
    String getSiteCode();
    String getSiteName();

    Long getItemId();
    String getItemCode();
    String getItemName();

    String getUnit();
    String getMonth();

    Double getQuantity();
    Double getImportQuantity();
    Double getExportQuantity();
    Double getInitialQuantity();

}
