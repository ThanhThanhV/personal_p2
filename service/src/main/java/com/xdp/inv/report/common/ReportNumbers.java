package com.xdp.inv.report.common;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Chuẩn hóa giá trị số đọc từ JDBC và dữ liệu báo cáo. */
public final class ReportNumbers {
    private ReportNumbers() { }

    public static BigDecimal decimal(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    public static BigDecimal decimal(ResultSet resultSet, String column) throws SQLException {
        return decimal(resultSet.getBigDecimal(column));
    }

    public static Integer integer(Object value) {
        return value == null ? null : ((Number) value).intValue();
    }
}
