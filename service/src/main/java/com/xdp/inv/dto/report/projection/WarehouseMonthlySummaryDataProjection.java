package com.xdp.inv.dto.report.projection;

import com.xdp.inv.model.WarehouseMonthlySummary;

public interface WarehouseMonthlySummaryDataProjection {

    WarehouseMonthlySummary getSummary();

    String getSiteCode();

    String getSiteName();

    String getWarehouseCode();

    String getWarehouseName();

    String getLocationCode();

    String getLocationName();

    String getItemCode();

    String getItemName();

    Long getGoodsTypeId();

    String getGoodsTypeCode();

    String getGoodsTypeName();

    Long getGoodsGroupId();

    String getGoodsGroupCode();

    String getGoodsGroupName();

    String getUnit();
}
