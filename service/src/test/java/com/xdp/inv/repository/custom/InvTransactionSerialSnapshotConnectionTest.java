package com.xdp.inv.repository.custom;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.serial.support.SerialPolicySnapshot;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.sql.*;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.*;

class InvTransactionSerialSnapshotConnectionTest {

    @Test
    void loiJdbcBaoLoiLuuPhieuVaRollbackKhongBaoNhamValidationSerial() throws Exception {
        try (Fixture fixture = new Fixture();
             MockedStatic<StaticContextAccessor> accessor = mockStatic(StaticContextAccessor.class)) {
            SQLException original = new SQLException("SQL constraint detail", "23505");
            when(fixture.snapshotStatement.executeBatch()).thenThrow(original);
            accessor.when(() -> StaticContextAccessor.getBean(TenantManager.class)).thenReturn(fixture.tenantManager);
            assertThatThrownBy(() -> fixture.transaction.executeWithoutResult(status ->
                    fixture.repository.updateSerialPolicySnapshots(RequestContext.of(137L, "test"),
                            List.of(InvTransaction.builder().id(11L).build()))))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> {
                        assertThat(failure.getCode()).isEqualTo(ValidationCode.inv_header_validate_persistence_failed.getCode());
                        assertThat(failure.getCause()).isSameAs(original);
                        assertThat(failure.getMessage()).doesNotContain("SQL constraint detail");
                    });
            verify(fixture.documentConnection).rollback();
            verify(fixture.documentConnection, never()).commit();
            verify(fixture.documentConnection).close();
            verifyNoInteractions(fixture.separateConnection);
        }
    }

    @Test
    void thieuTransactionPhaiChanTruocKhiMoConnection() {
        InvTransactionCustomRepo repository = new InvTransactionCustomRepo();
        assertThatThrownBy(() -> repository.updateSerialPolicySnapshots(RequestContext.of(137L, "test"),
                List.of(InvTransaction.builder().id(11L).build())))
                .isInstanceOfSatisfying(BusinessException.class, failure ->
                        assertThat(failure.getCode()).isEqualTo(ValidationCode.inv_header_validate_transaction_required.getCode()));
        assertThat(repository.updateSerialPolicySnapshots(RequestContext.of(137L, "test"), List.of())).isZero();
    }

    @ParameterizedTest
    @CsvSource({"false, false", "false, true", "true, false", "true, true"})
    void snapshotDungConnectionDangLuuPhieuVaCommitRollbackCungSpring(
            boolean rollback, boolean serialRequired) throws Exception {
        InvTransaction row = InvTransaction.builder().id(11L)
                .data(new HashMap<>(Map.of("auditReference", "AUDIT-20264309-000192"))).build();
        new SerialPolicySnapshot(1, serialRequired, "system", false).writeTo(row);

        try (Fixture fixture = new Fixture();
             MockedStatic<StaticContextAccessor> accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(TenantManager.class))
                    .thenReturn(fixture.tenantManager);
            Runnable save = () -> fixture.transaction.executeWithoutResult(status -> {
                fixture.materializeDocumentConnection();
                assertThat(fixture.repository.updateSerialPolicySnapshots(
                        RequestContext.of(137L, "test"), List.of(row))).isEqualTo(1);
                if (rollback) {
                    throw new IllegalStateException("Loi sau khi luu snapshot");
                }
            });
            if (rollback) {
                assertThatThrownBy(save::run).isInstanceOf(IllegalStateException.class);
                verify(fixture.documentConnection).rollback();
                verify(fixture.documentConnection, never()).commit();
            } else {
                save.run();
                verify(fixture.documentConnection).commit();
                verify(fixture.documentConnection, never()).rollback();
            }
            verify(fixture.tenantManager).setCurrentTenant("137");
            verify(fixture.tenantManager, never()).getMultiTenantDataSource();
            verify(fixture.routingDataSource, times(1)).getConnection();
            verify(fixture.documentConnection).close();
            verifyNoInteractions(fixture.separateConnection);
            verify(fixture.snapshotStatement).setObject(1,
                    "{\"auditReference\":\"AUDIT-20264309-000192\",\"serialPolicy\":{\"version\":1,\"required\":"
                            + serialRequired + ",\"sourceType\":\"system\",\"frozen\":false}}");
            verify(fixture.snapshotStatement).setObject(3, 137L);
            verify(fixture.snapshotStatement).setObject(4, 11L);
        }
    }

    @Test
    void giuMotBatchVaDemSuccessNoInfoChoNhieuDong() throws Exception {
        List<InvTransaction> rows = List.of(
                InvTransaction.builder().id(11L).build(),
                InvTransaction.builder().id(12L).build());

        try (Fixture fixture = new Fixture();
             MockedStatic<StaticContextAccessor> accessor = mockStatic(StaticContextAccessor.class)) {
            when(fixture.snapshotStatement.executeBatch()).thenReturn(new int[]{1, Statement.SUCCESS_NO_INFO});
            accessor.when(() -> StaticContextAccessor.getBean(TenantManager.class))
                    .thenReturn(fixture.tenantManager);
            fixture.transaction.executeWithoutResult(status -> {
                fixture.materializeDocumentConnection();
                assertThat(fixture.repository.updateSerialPolicySnapshots(
                        RequestContext.of(137L, "test"), rows)).isEqualTo(2);
            });
            verify(fixture.snapshotStatement, times(2)).addBatch();
            verify(fixture.snapshotStatement).executeBatch();
            verify(fixture.snapshotStatement, times(2)).setObject(3, 137L);
            verify(fixture.snapshotStatement).setObject(4, 12L);
        }
    }

    @ParameterizedTest
    @CsvSource({"false", "true"})
    void expirySnapshotSharesDocumentConnectionAndRollback(boolean rollback) throws Exception {
        try (Fixture fixture = new Fixture();
             MockedStatic<StaticContextAccessor> accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(TenantManager.class)).thenReturn(fixture.tenantManager);
            Instant manufacture = Instant.parse("2026-10-01T00:00:00Z");
            Instant expiry = Instant.parse("2026-10-31T17:00:00Z");
            InvTransactionDTO line = InvTransactionDTO.builder().id(11L).manufacturedAt(manufacture).expiredAt(expiry)
                    .data(Map.of("expiryPolicy", Map.of("policyVersion", 3), "serialPolicy", Map.of("required", true)))
                    .build();
            Runnable save = () -> fixture.transaction.executeWithoutResult(status -> {
                fixture.materializeDocumentConnection();
                fixture.repository.updateExpirySnapshots(RequestContext.of(137L, "test"), List.of(line));
                if (rollback)
                    throw new IllegalStateException("Later document failure");
            });
            if (rollback) {
                assertThatThrownBy(save::run).isInstanceOf(IllegalStateException.class);
                verify(fixture.documentConnection).rollback();
                verify(fixture.documentConnection, never()).commit();
            } else {
                save.run();
                verify(fixture.documentConnection).commit();
                verify(fixture.documentConnection, never()).rollback();
            }
            verify(fixture.routingDataSource, times(1)).getConnection();
            verifyNoInteractions(fixture.separateConnection);
            verify(fixture.snapshotStatement).setObject(1, Timestamp.from(manufacture));
            verify(fixture.snapshotStatement).setObject(2, Timestamp.from(expiry));
            ArgumentCaptor<Object> snapshot = ArgumentCaptor.forClass(Object.class);
            verify(fixture.snapshotStatement).setObject(eq(3), snapshot.capture());
            assertThat(snapshot.getValue().toString()).contains("expiryPolicy", "serialPolicy", "policyVersion");
            verify(fixture.snapshotStatement).setObject(6, 137L);
            verify(fixture.snapshotStatement).setObject(7, 11L);
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {0, Statement.EXECUTE_FAILED})
    void expirySnapshotMissingRowsOrFailedBatchRollsBack(int count) throws Exception {
        try (Fixture fixture = new Fixture();
             MockedStatic<StaticContextAccessor> accessor = mockStatic(StaticContextAccessor.class)) {
            when(fixture.snapshotStatement.executeBatch()).thenReturn(new int[]{count});
            accessor.when(() -> StaticContextAccessor.getBean(TenantManager.class)).thenReturn(fixture.tenantManager);
            assertThatThrownBy(() -> fixture.transaction.executeWithoutResult(
                    status -> fixture.repository.updateExpirySnapshots(RequestContext.of(137L, "test"),
                            List.of(InvTransactionDTO.builder().id(11L).build()))))
                    .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                            .isEqualTo(ValidationCode.inv_header_validate_persistence_failed.getCode()));
            verify(fixture.documentConnection).rollback();
            verify(fixture.documentConnection, never()).commit();
            verifyNoInteractions(fixture.separateConnection);
        }
    }

    @Test
    void expirySnapshotRequiresActiveTransaction() {
        InvTransactionCustomRepo repository = new InvTransactionCustomRepo();
        assertThatThrownBy(() -> repository.updateExpirySnapshots(RequestContext.of(137L, "test"),
                List.of(InvTransactionDTO.builder().id(11L).build())))
                .isInstanceOfSatisfying(BusinessException.class, failure -> assertThat(failure.getCode())
                        .isEqualTo(ValidationCode.inv_header_validate_transaction_required.getCode()));
    }

    private static class Fixture implements AutoCloseable {
        final TenantManager tenantManager = mock(TenantManager.class);
        final AbstractRoutingDataSource routingDataSource = mock(AbstractRoutingDataSource.class);
        final Connection documentConnection = mock(Connection.class);
        final Connection separateConnection = mock(Connection.class);
        final PreparedStatement documentStatement = mock(PreparedStatement.class);
        final PreparedStatement snapshotStatement = mock(PreparedStatement.class);
        final AnnotationConfigApplicationContext applicationContext = new AnnotationConfigApplicationContext();
        final InvTransactionCustomRepo repository;
        final LazyConnectionDataSourceProxy springDataSource;
        final TransactionTemplate transaction;

        Fixture() throws Exception {
            when(routingDataSource.getConnection()).thenReturn(documentConnection, separateConnection);
            when(documentConnection.getAutoCommit()).thenReturn(true);
            when(documentConnection.prepareStatement(contains("UPDATE"))).thenReturn(snapshotStatement);
            when(documentConnection.prepareStatement("INSERT document")).thenReturn(documentStatement);
            when(snapshotStatement.executeBatch()).thenReturn(new int[]{1});
            PreparedStatement invisibleSnapshotStatement = mock(PreparedStatement.class);
            when(separateConnection.prepareStatement(anyString())).thenReturn(invisibleSnapshotStatement);
            when(invisibleSnapshotStatement.executeBatch()).thenReturn(new int[]{0});
            when(tenantManager.getMultiTenantDataSource()).thenReturn(routingDataSource);
            // ns-lib exposes the raw router, while Spring binds its lazy proxy as the resource key.
            springDataSource = new LazyConnectionDataSourceProxy(routingDataSource);
            springDataSource.setDefaultAutoCommit(true);
            springDataSource.setDefaultTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
            applicationContext.registerBean(DataSource.class, () -> springDataSource);
            applicationContext.registerBean(InvTransactionCustomRepo.class);
            applicationContext.refresh();
            repository = applicationContext.getBean(InvTransactionCustomRepo.class);
            ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_snapshot_test");
            transaction = new TransactionTemplate(new DataSourceTransactionManager(springDataSource));
        }

        void materializeDocumentConnection() {
            Connection connection = DataSourceUtils.getConnection(springDataSource);
            try (PreparedStatement ignored = connection.prepareStatement("INSERT document")) {
                // Materialize the physical connection already used by the document JDBC batch.
            } catch (SQLException exception) {
                throw new AssertionError(exception);
            } finally {
                DataSourceUtils.releaseConnection(connection, springDataSource);
            }
        }

        @Override
        public void close() {
            applicationContext.close();
        }
    }
}
