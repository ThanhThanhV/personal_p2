package com.xdp.inv.repository;

import java.time.Instant;

/** Projection native query; PostgreSQL timestamptz được JDBC driver trả về dưới dạng Instant. */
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
