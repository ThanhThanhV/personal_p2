package com.xdp.inv.handler.cancel_document.process;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

import java.sql.Connection;

/**
 * Tiện ích JDBC dùng chung connection do Spring quản lý; không tự commit/rollback.
 */
final class CancellationSql {
    private static final ObjectMapper JSON = new ObjectMapper();

    private CancellationSql() {
    }

    static NamedParameterJdbcTemplate jdbc(Connection connection) {
        return new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true));
    }

    static String json(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize cancellation plan", e);
        }
    }
}
