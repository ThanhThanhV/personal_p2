package com.xdp.inv.repository.custom;

import java.sql.PreparedStatement;
import java.sql.SQLException;

/** Gan tham so cho mot dong trong batch JDBC cua serial. */
@FunctionalInterface
interface SerialStatementBinder<T> {

    void bind(PreparedStatement statement, T row) throws SQLException;
}
