package com.xdp.inv.repository.custom;

import lombok.AccessLevel;
import lombok.NoArgsConstructor;

import java.sql.PreparedStatement;
import java.sql.SQLException;

/**
 * Bind tham số JDBC tuần tự theo đúng thứ tự khai báo, tránh phải tự quản lý chỉ số 1, 2, 3...
 */
@NoArgsConstructor(access = AccessLevel.PRIVATE)
public final class JdbcParameterBinder {

    public static void bind(PreparedStatement statement, Object... parameters) throws SQLException {
        for (int position = 0; position < parameters.length; position++) {
            Object parameter = parameters[position];
            int jdbcIndex = position + 1;

            if (parameter instanceof TypedParameter typedParameter) {
                statement.setObject(jdbcIndex, typedParameter.value(), typedParameter.sqlType());
            } else {
                statement.setObject(jdbcIndex, parameter);
            }
        }
    }

    public static TypedParameter typed(Object value, int sqlType) {
        return new TypedParameter(value, sqlType);
    }

    /** Dùng cho câu SQL có nhánh điều kiện nhưng vẫn cần duy trì một con trỏ tham số liên tục. */
    public static Cursor cursor(PreparedStatement statement) {
        return new Cursor(statement);
    }

    public static final class Cursor {
        private final PreparedStatement statement;
        private int nextIndex = 1;

        private Cursor(PreparedStatement statement) {
            this.statement = statement;
        }

        public Cursor bind(Object value) throws SQLException {
            statement.setObject(nextIndex++, value);
            return this;
        }

        public Cursor bind(Object value, int sqlType) throws SQLException {
            statement.setObject(nextIndex++, value, sqlType);
            return this;
        }

        public Cursor bindNull(int sqlType) throws SQLException {
            statement.setNull(nextIndex++, sqlType);
            return this;
        }
    }

    public record TypedParameter(Object value, int sqlType) {
    }
}
