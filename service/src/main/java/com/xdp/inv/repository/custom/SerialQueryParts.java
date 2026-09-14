package com.xdp.inv.repository.custom;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

/** Predicate va parameter cua mot truy van dong serial. */
final class SerialQueryParts {

    final StringBuilder where = new StringBuilder(" WHERE serial.company_id = :companyId");
    final MapSqlParameterSource parameters = new MapSqlParameterSource();
}
