package com.xdp.inv.report.inventory_status.dto;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public record InventoryStatusReportResponse(
        LocalDate fromMonth,

        LocalDate toMonth,

        Instant dataAsOf,

        InventoryStatusReportTotal total,

        List<InventoryStatusReportRow> content,

        int page,

        int size,

        long totalElements,

        int totalPages
) {}
