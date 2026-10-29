package com.xdp.inv.repository;

import java.time.Instant;

/**
 * Projection danh mục lô: mốc hiệu lực, NSX và HSD dùng Instant,
 * đồng nhất với entity và response khi đọc PostgreSQL timestamptz.
 */
public interface EligibleLotCatalogProjection {
    Long getCatalogId();

    String getCode();

    String getName();

    Instant getValidFrom();

    Instant getValidTo();

    String getUsageStatus();

    Long getLotId();

    String getBindingLevel();

    Long getWarehouseBindingId();

    Long getLocationBindingId();

    Long getMatchedLocationId();

    Instant getManufacturedAt();

    Instant getExpiredAt();
}
