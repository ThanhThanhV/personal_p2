package com.xdp.inv.report.closing_inventory.dto;

import java.math.BigDecimal;

public record ClosingInventoryReportTotal(
        BigDecimal closingQty,

        BigDecimal closingAmount,

        BigDecimal averageCost,

        boolean mixedUnits
) {}
