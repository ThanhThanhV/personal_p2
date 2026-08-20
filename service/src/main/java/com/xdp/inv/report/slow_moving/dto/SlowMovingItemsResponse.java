package com.xdp.inv.report.slow_moving.dto;

import java.util.List;

public record SlowMovingItemsResponse(
        List<SlowMovingItemsRow> content,
        long totalElements,
        int page,
        int size,
        int totalPages
) {
}

