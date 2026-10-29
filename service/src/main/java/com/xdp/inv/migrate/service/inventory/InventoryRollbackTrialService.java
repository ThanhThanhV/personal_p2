package com.xdp.inv.migrate.service.inventory;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.MessageContext;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

/** GI/Transfer vẫn giữ rào phụ thuộc hiện hữu; check phải thực thi cả kế hoạch rồi rollback, không chỉ đọc metadata. */
@Service
@RequiredArgsConstructor
public class InventoryRollbackTrialService {
    private final DataSource dataSource;

    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> run(RequestContext context, boolean checkOnly, Supplier<Map<String, Object>> action) {
        Connection connection = null;
        Savepoint savepoint = null;
        try {
            connection = DataSourceUtils.getConnection(dataSource);
            if (connection.getAutoCommit()) {
                throw new IllegalStateException("Rollback Kho phải chạy trong transaction.");
            }
            if (checkOnly) {
                savepoint = connection.setSavepoint();
            }
            Map<String, Object> result = new LinkedHashMap<>(action.get());
            if (checkOnly) {
                connection.rollback(savepoint);
                connection.releaseSavepoint(savepoint);
                savepoint = null;
                result.put("checkOnly", true);
                result.put("message", MessageContext.getMessage("inventory_migrate.rollback.checked"));
            }
            return result;
        } catch (RuntimeException | SQLException exception) {
            if (savepoint != null) {
                try {
                    connection.rollback(savepoint);
                } catch (SQLException rollbackFailure) {
                    exception.addSuppressed(rollbackFailure);
                }
            }
            if (exception instanceof InventoryWorkspaceValidationException validation) {
                InventoryWorkspaceValidationException failure = InventoryResyncErrors.from(
                        validation.getReport(), "inventory_migrate.rollback");
                failure.initCause(validation);
                throw failure;
            }
            Throwable cause = exception;
            while (cause != null && !(cause instanceof SQLException)) {
                cause = cause.getCause();
            }
            String reason = cause == null ? exception.getMessage()
                    : MessageContext.getMessage("inventory_migrate.rollback.database_failed");
            InventoryWorkspaceValidationException failure = InventoryResyncErrors.from(Map.of(
                    "companyId", context.getCompanyId(), "operation", "rollback", "readyToMerge", false,
                    "totalErrors", 1, "issues", List.of(Map.of("table", "inventory",
                            "totalRows", 1, "details", List.of(Map.of("message", String.valueOf(reason)))))),
                    "inventory_migrate.rollback");
            failure.initCause(exception);
            throw failure;
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }
}
