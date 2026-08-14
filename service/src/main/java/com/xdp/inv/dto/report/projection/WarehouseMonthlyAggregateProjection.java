package com.xdp.inv.dto.report.projection;

import java.math.BigDecimal;
import java.time.LocalDate;

public interface WarehouseMonthlyAggregateProjection {
    LocalDate getMonthDate();
    BigDecimal getOpeningQty();
    BigDecimal getOpeningAmount();
    BigDecimal getImportQty();
    BigDecimal getImportAmount();
    BigDecimal getExportQty();
    BigDecimal getExportAmount();
    BigDecimal getClosingQty();
    BigDecimal getClosingAmount();
}
