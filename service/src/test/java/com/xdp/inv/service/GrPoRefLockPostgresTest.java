package com.xdp.inv.service;
import com.xdp.inv.repository.LogSyncDataRepo;

import com.xdp.inv.repository.custom.InvTransactionCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.config.YamlPropertiesFactoryBean;
import org.springframework.core.env.PropertiesPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/** Hai connection PostgreSQL that; chi khoa transaction, khong doc/ghi bang nghiep vu. */
@EnabledIfEnvironmentVariable(named = "GR_PO_LOCK_DB_TEST", matches = "true")
class GrPoRefLockPostgresTest {

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void cungCompanyBiChanKhacCompanyDocLapVaKetThucTransactionNhaKhoa(boolean rollback) throws SQLException {
        YamlPropertiesFactoryBean yaml = new YamlPropertiesFactoryBean();
        yaml.setResources(new ClassPathResource("application-dev.yml"));
        StandardEnvironment environment = new StandardEnvironment();
        environment.getPropertySources().addLast(new PropertiesPropertySource("dev-lock-test",
                Objects.requireNonNull(yaml.getObject())));
        String url = environment.getRequiredProperty("spring.datasource.url");
        assertThat(url).startsWith("jdbc:postgresql:");
        DriverManagerDataSource dataSource = new DriverManagerDataSource(url,
                environment.getRequiredProperty("spring.datasource.username"),
                environment.getRequiredProperty("spring.datasource.password"));
        // Neu co request dev dang giu khoa thi fail som, khong cho test treo vo han.
        Properties connectionProperties = new Properties();
        connectionProperties.setProperty("options", "-c lock_timeout=3000 -c statement_timeout=5000");
        connectionProperties.setProperty("connectTimeout", "5");
        dataSource.setConnectionProperties(connectionProperties);
        GrPoRefService service = new GrPoRefService(mock(SharedGrHeaderAPI.class),
                mock(SharedGrTransactionAPI.class), mock(SharedRefUsagePoAPI.class),
                mock(InvTransactionCustomRepo.class), dataSource, mock(LogSyncDataService.class), mock(LogSyncDataRepo.class));
        TransactionTemplate transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        transaction.setReadOnly(true);
        transaction.setTimeout(10);
        long companyId = 3812515317493760L;

        try (Connection other = dataSource.getConnection()) {
            other.setReadOnly(true);
            other.setAutoCommit(false);
            transaction.executeWithoutResult(status -> {
                service.lock(RequestContext.of(companyId, "lock-test"));
                // Khoa lap tren cung transaction khong duoc tu chan chinh no.
                service.lock(RequestContext.of(companyId, "lock-test"));
                try {
                    assertThat(tryLock(other, companyId)).isFalse();
                    assertThat(tryLock(other, companyId + (1L << Integer.SIZE))).isTrue();
                    assertThat(tryLock(other, 137L)).isTrue();
                    assertThat(tryLock(other, Long.MAX_VALUE)).isTrue();
                    other.rollback();
                } catch (SQLException error) {
                    throw new AssertionError(error);
                }
                if (rollback) {
                    status.setRollbackOnly();
                }
            });
            assertThat(tryLock(other, companyId)).isTrue();
            other.rollback();
        }
    }

    private boolean tryLock(Connection connection, long companyId) throws SQLException {
        String sql = GrPoRefService.LOCK_SQL.replace("pg_advisory_xact_lock", "pg_try_advisory_xact_lock");
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            statement.setQueryTimeout(5);
            statement.setLong(1, companyId);
            try (ResultSet result = statement.executeQuery()) {
                assertThat(result.next()).isTrue();
                return result.getBoolean(1);
            }
        }
    }
}
