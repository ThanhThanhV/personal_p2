package com.xdp.inv.repository;

import java.time.OffsetDateTime;

/**
 * Projection native query; giữ Instant để PostgreSQL so sánh timestamptz chính xác.
 */
public interface EligibleLotCatalogProjection {
    Long getCatalogId();

    String getCode();

    String getName();

    OffsetDateTime getValidFrom();

    OffsetDateTime getValidTo();

    String getUsageStatus();

    Long getLotId();

    String getBindingLevel();

    Long getWarehouseBindingId();

    Long getLocationBindingId();

    Long getMatchedLocationId();

    OffsetDateTime getManufacturedAt();

    OffsetDateTime getExpiredAt();
}
