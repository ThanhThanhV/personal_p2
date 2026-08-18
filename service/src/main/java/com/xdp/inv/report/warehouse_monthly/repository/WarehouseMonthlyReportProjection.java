package com.xdp.inv.report.warehouse_monthly.repository;

import java.math.BigDecimal;
import java.time.LocalDate;

public interface WarehouseMonthlyReportProjection {
    LocalDate getMonthDate();
    Long getSiteId();
    Long getWarehouseId();
    String getLocationType();
    Long getLocationId();
    Long getItemId();
    String getItemCode();
    String getItemName();
    Long getGoodsTypeId();
    String getGoodsTypeCode();
    String getGoodsTypeName();
    Long getGoodsGroupId();
    String getGoodsGroupCode();
    String getGoodsGroupName();
    String getUnit();
    BigDecimal getOpeningQty();
    BigDecimal getOpeningAmount();
    BigDecimal getImportQty();
    BigDecimal getImportAmount();
    BigDecimal getExportQty();
    BigDecimal getExportAmount();
    BigDecimal getClosingQty();
    BigDecimal getClosingAmount();
    BigDecimal getAverageCost();
    Long getTotalRows();
}
