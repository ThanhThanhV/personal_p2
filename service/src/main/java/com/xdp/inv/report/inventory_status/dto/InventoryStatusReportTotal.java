package com.xdp.inv.report.inventory_status.dto;

import java.math.BigDecimal;

public record InventoryStatusReportTotal(
        BigDecimal openingStock,

        BigDecimal inboundDuringPeriod,

        BigDecimal outboundDuringPeriod,

        BigDecimal endingInventory,

        boolean mixedUnits
) {}
