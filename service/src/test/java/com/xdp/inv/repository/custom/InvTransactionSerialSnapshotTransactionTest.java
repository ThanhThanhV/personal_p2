package com.xdp.inv.repository.custom;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.serial.support.SerialPolicySnapshot;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.lib.utils.StaticContextAccessor;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.lookup.AbstractRoutingDataSource;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class InvTransactionSerialSnapshotTransactionTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void snapshotTaoMoiVaGuiDuyetPhaiRollbackCungPhieu(boolean daLuuPhieu) throws Exception {
        try (HikariDataSource physical = new HikariDataSource()) {
            physical.setJdbcUrl("jdbc:h2:mem:" + UUID.randomUUID() + ";MODE=PostgreSQL");
            AbstractRoutingDataSource routing = new AbstractRoutingDataSource() {
                @Override
                protected Object determineCurrentLookupKey() {
                    return "137";
                }
            };
            routing.setTargetDataSources(Map.of("137", physical));
            routing.afterPropertiesSet();
            JdbcTemplate jdbc = new JdbcTemplate(routing);
            jdbc.execute("CREATE TABLE inv_transaction (id BIGINT PRIMARY KEY, company_id BIGINT, "
                    + "data TEXT, update_by VARCHAR(255), modified_date TIMESTAMP, version BIGINT)");
            if (daLuuPhieu) {
                jdbc.update("INSERT INTO inv_transaction (id, company_id, version) VALUES (1, 137, 0)");
            }
            TenantManager tenantManager = mock(TenantManager.class);
            when(tenantManager.getCurrentDataSource()).thenReturn(physical);
            when(tenantManager.getMultiTenantDataSource()).thenReturn(routing);
            InvTransactionCustomRepo repository = new InvTransactionCustomRepo();
            ReflectionTestUtils.setField(repository, "dbSchema", "PUBLIC");
            TransactionTemplate tx = new TransactionTemplate(new DataSourceTransactionManager(routing));

            try (var accessor = mockStatic(StaticContextAccessor.class)) {
                accessor.when(() -> StaticContextAccessor.getBean(TenantManager.class))
                        .thenReturn(tenantManager);
                tx.executeWithoutResult(status -> {
                    if (!daLuuPhieu) {
                        jdbc.update("INSERT INTO inv_transaction (id, company_id, version) VALUES (1, 137, 0)");
                    }
                    InvTransaction row = InvTransaction.builder().id(1L).build();
                    new SerialPolicySnapshot(1, false, "system", daLuuPhieu).writeTo(row);
                    assertThat(repository.updateSerialPolicySnapshots(
                            RequestContext.of(137L, "test"), List.of(row))).isEqualTo(1);
                    assertThat(jdbc.queryForObject("SELECT data FROM inv_transaction WHERE id=1", String.class))
                            .contains("serialPolicy", "\"required\":false", "\"frozen\":" + daLuuPhieu);
                    assertThat(jdbc.queryForObject("SELECT version FROM inv_transaction WHERE id=1", Long.class))
                            .isEqualTo(1L);
                    assertThat(repository.updateSerialPolicySnapshots(
                            RequestContext.of(138L, "test"), List.of(row))).isZero();
                    status.setRollbackOnly();
                });
                assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM inv_transaction", Integer.class))
                        .isEqualTo(daLuuPhieu ? 1 : 0);
                if (daLuuPhieu) {
                    // Loi sau buoc dong bang snapshot phai khoi phuc du lieu va version cu.
                    assertThat(jdbc.queryForObject("SELECT data FROM inv_transaction WHERE id=1", String.class))
                            .isNull();
                    assertThat(jdbc.queryForObject("SELECT version FROM inv_transaction WHERE id=1", Long.class))
                            .isZero();
                }
                verify(tenantManager).setCurrentTenant("137");
            }
        }
    }
}
