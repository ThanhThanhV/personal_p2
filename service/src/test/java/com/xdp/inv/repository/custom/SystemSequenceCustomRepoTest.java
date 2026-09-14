package com.xdp.inv.repository.custom;

import com.xdp.lib.tenant.TenantManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SystemSequenceCustomRepoTest {

    @AfterEach
    void clearTransactionFlag() {
        TransactionSynchronizationManager.setActualTransactionActive(false);
    }

    @Test
    void allocatesRangeWithOneAtomicDatabaseCall() throws Exception {
        TenantManager tenantManager = mock(TenantManager.class);
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        PreparedStatement statement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.prepareStatement(contains("ON CONFLICT (cid, code) DO UPDATE")))
                .thenReturn(statement);
        when(statement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getLong(1)).thenReturn(1_010L);
        SystemSequenceCustomRepo repository =
                new SystemSequenceCustomRepo(tenantManager, dataSource);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        TransactionSynchronizationManager.setActualTransactionActive(true);

        long lastValue = repository.allocateRange(137L, "serial_", 1_000);

        assertThat(lastValue).isEqualTo(1_010L);
        verify(statement, times(1)).executeQuery();
        verify(statement).setLong(1, 137L);
        verify(statement).setString(2, "serial_");
        verify(statement).setInt(3, 1_000);
    }
}
