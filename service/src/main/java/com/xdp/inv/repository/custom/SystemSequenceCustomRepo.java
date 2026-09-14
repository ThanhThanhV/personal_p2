package com.xdp.inv.repository.custom;

import com.xdp.lib.tenant.TenantManager;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

import static com.xdp.inv.utils.ValidateUtils.resolveMessage;

@Repository
@RequiredArgsConstructor
public class SystemSequenceCustomRepo {

    private final TenantManager tenantManager;
    private final DataSource dataSource;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    /**
     * Cap phat mot dai sequence bang duy nhat mot cau lenh nguyen tu.
     * Database tu xu ly tranh trung khi nhieu request cap phat dong thoi.
     */
    public long allocateRange(Long companyId, String code, int quantity) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(resolveMessage(ValidationCode.serial_validate_transaction_required));
        }
        try {
            tenantManager.setCurrentTenant(companyId.toString());
        } catch (Exception exception) {
            throw new IllegalStateException(
                    resolveMessage(ValidationCode.serial_validate_datasource_unavailable), exception);
        }

        String sql = """
                INSERT INTO %s.system_sequence AS current_sequence (cid, code, current_value)
                VALUES (?, ?, ?)
                ON CONFLICT (cid, code) DO UPDATE
                SET current_value = current_sequence.current_value + EXCLUDED.current_value
                RETURNING current_value
                """.formatted(dbSchema);
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            int parameter = 1;
            statement.setLong(parameter++, companyId);
            statement.setString(parameter++, code);
            statement.setInt(parameter++, quantity);
            try (ResultSet resultSet = statement.executeQuery()) {
                if (!resultSet.next()) {
                    throw new IllegalStateException(
                            resolveMessage(ValidationCode.serial_validate_sequence_allocate_failed));
                }
                return resultSet.getLong(1);
            }
        } catch (SQLException exception) {
            throw new DataAccessResourceFailureException(
                    resolveMessage(ValidationCode.serial_validate_sequence_allocate_failed), exception);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

}
