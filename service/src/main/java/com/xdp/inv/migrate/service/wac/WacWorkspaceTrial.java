package com.xdp.inv.migrate.service.wac;

import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/** Chạy đúng writer workspace trong savepoint; check không giữ dữ liệu thử sau khi outer transaction commit. */
final class WacWorkspaceTrial {

    private WacWorkspaceTrial() {
    }

    static Map<String, Object> execute(NamedParameterJdbcTemplate jdbc, Supplier<Map<String, Object>> rebuild) {
        DataSource source = Objects.requireNonNull(jdbc.getJdbcTemplate().getDataSource(), "WAC datasource is required");
        Connection connection = DataSourceUtils.getConnection(source);
        Savepoint savepoint = null;
        try {
            if (connection.getAutoCommit()) {
                throw failure("WAC_TRIAL_TRANSACTION_REQUIRED",
                        "Check dựng từ chứng từ cần transaction để rollback dữ liệu thử; chưa chạy dựng workspace.", null);
            }
            savepoint = connection.setSavepoint();
            return rebuild.get();
        } catch (SQLException cause) {
            throw failure("WAC_TRIAL_SAVEPOINT_FAILED",
                    "Không tạo được điểm rollback khi check WAC. Chưa chốt dữ liệu; kiểm kết nối DB rồi chạy lại.", cause);
        } finally {
            try {
                if (savepoint != null) {
                    // PostgreSQL cũng nhả khóa lấy sau savepoint. Không giữ dữ liệu thử khi controller trả success.
                    connection.rollback(savepoint);
                    connection.releaseSavepoint(savepoint);
                }
            } catch (SQLException cause) {
                throw failure("WAC_TRIAL_ROLLBACK_FAILED",
                        "Không hoàn tất rollback dữ liệu thử WAC. Toàn bộ transaction phải rollback; kiểm DB rồi check lại.", cause);
            } finally {
                DataSourceUtils.releaseConnection(connection, source);
            }
        }
    }

    private static InventoryWorkspaceValidationException failure(String rule, String message, SQLException cause) {
        InventoryWorkspaceValidationException failure = new InventoryWorkspaceValidationException(
                Map.of("readyToRecalculate", false, "readyToMerge", false, "totalErrors", 1L,
                        "issues", List.of(Map.of("rule", rule, "message", message))), message);
        if (cause != null) {
            failure.initCause(cause);
        }
        return failure;
    }
}
