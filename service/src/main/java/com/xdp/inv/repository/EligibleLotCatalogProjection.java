package com.xdp.inv.repository;

import java.time.Instant;

/**
 * Projection native query; giữ Instant để PostgreSQL so sánh timestamptz chính xác.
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
