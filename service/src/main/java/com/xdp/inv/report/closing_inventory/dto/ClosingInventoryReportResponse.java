package com.xdp.inv.report.closing_inventory.dto;

import java.time.Instant;
import java.util.List;

public record ClosingInventoryReportResponse(
        Instant dataAsOf,

        ClosingInventoryReportTotal total,

        List<ClosingInventoryReportRow> content,

        int page,

        int size,

        long totalElements,

        int totalPages
) {}
