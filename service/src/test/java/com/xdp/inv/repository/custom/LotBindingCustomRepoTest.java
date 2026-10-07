package com.xdp.inv.repository.custom;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.model.LotBinding;
import com.xdp.inv.service.ManualLotReceiptResolver.PendingBinding;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class LotBindingCustomRepoTest {
    private DriverManagerDataSource dataSource;
    private JdbcTemplate jdbc;
    private TransactionTemplate transaction;
    private LotBindingCustomRepo repo;
    private final RequestContext context = RequestContext.of(137L, "tester");

    @BeforeEach
    void setUp() {
        dataSource = new DriverManagerDataSource("jdbc:h2:mem:binding-test;DB_CLOSE_DELAY=-1", "sa", "");
        jdbc = new JdbcTemplate(dataSource);
        jdbc.execute("CREATE SCHEMA IF NOT EXISTS scm_inv_service_h2");
        jdbc.execute("DROP TABLE IF EXISTS scm_inv_service_h2.lot_binding");
        jdbc.execute("""
                CREATE TABLE scm_inv_service_h2.lot_binding (
                    id BIGINT PRIMARY KEY, company_id BIGINT NOT NULL, lot_catalog_id BIGINT NOT NULL,
                    item_id BIGINT, site_id BIGINT, warehouse_id BIGINT, binding_level VARCHAR(20),
                    location_id BIGINT, first_source_type VARCHAR(20), first_header_id BIGINT,
                    first_transaction_id BIGINT, first_used_at TIMESTAMP, last_used_at TIMESTAMP,
                    state VARCHAR(20), status INTEGER, version BIGINT NOT NULL,
                    create_by VARCHAR(255), create_date TIMESTAMP, update_by VARCHAR(255), modified_date TIMESTAMP,
                    UNIQUE (company_id, lot_catalog_id))
                """);
        transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));
        repo = new LotBindingCustomRepo() {
            @Override public String getDBSchema() { return "scm_inv_service_h2"; }
            @Override public int getBatchSize() { return 2; }
        };
    }

    @Test
    void insertsAcrossBatchBoundaryAndUpdatesVersionWithoutChangingFirstUsage() {
        save(List.of(new PendingBinding(binding(1L), true), new PendingBinding(binding(2L), true),
                new PendingBinding(binding(3L), true)));
        LotBinding updated = binding(1L);
        updated.setVersion(0L);
        updated.setFirstHeaderId(999L);
        updated.setLastUsedAt(Instant.parse("2026-10-02T00:00:00Z"));
        save(List.of(new PendingBinding(updated, false)));
        assertThat(count()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT version FROM scm_inv_service_h2.lot_binding WHERE id=1", Long.class))
                .isEqualTo(1L);
        assertThat(jdbc.queryForObject("SELECT first_header_id FROM scm_inv_service_h2.lot_binding WHERE id=1", Long.class))
                .isEqualTo(90L);
    }

    @Test
    void staleVersionThrowsMessageAndRollsBackEarlierInsert() {
        save(List.of(new PendingBinding(binding(1L), true)));
        LotBinding stale = binding(1L);
        stale.setVersion(9L);
        assertFailure(List.of(new PendingBinding(binding(2L), true), new PendingBinding(stale, false)),
                ApplicationConstants.ValidationCode.lot_binding_concurrent_update);
        assertThat(count()).isEqualTo(1);
    }

    @Test
    void duplicateInsertThrowsMessageWithSqlCauseAndRollsBackBatch() {
        assertThatThrownBy(() -> save(List.of(new PendingBinding(binding(1L), true),
                new PendingBinding(binding(1L), true))))
                .isInstanceOfSatisfying(BusinessException.class, error -> {
                    assertThat(error.getCode()).isEqualTo(ApplicationConstants.ValidationCode.lot_binding_save_failed.getCode());
                    assertThat(error.getCause()).isInstanceOf(java.sql.SQLException.class);
                });
        assertThat(count()).isZero();
    }

    @Test
    void wrongTenantThrowsMessageAndRollsBackBatch() {
        LotBinding otherCompany = binding(2L);
        otherCompany.setCompanyId(138L);
        assertFailure(List.of(new PendingBinding(binding(1L), true), new PendingBinding(otherCompany, true)),
                ApplicationConstants.ValidationCode.lot_binding_company_mismatch);
        assertThat(count()).isZero();
    }

    @Test
    void emptyBatchDoesNotWrite() {
        save(List.of());
        assertThat(count()).isZero();
    }

    private void assertFailure(List<PendingBinding> records, ApplicationConstants.ValidationCode code) {
        assertThatThrownBy(() -> save(records)).isInstanceOfSatisfying(BusinessException.class,
                error -> assertThat(error.getCode()).isEqualTo(code.getCode()));
    }

    private void save(List<PendingBinding> records) {
        transaction.executeWithoutResult(status -> {
            var connection = DataSourceUtils.getConnection(dataSource);
            try {
                repo.processSaveAll(connection, context, records);
            } finally {
                DataSourceUtils.releaseConnection(connection, dataSource);
            }
        });
    }

    private int count() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM scm_inv_service_h2.lot_binding", Integer.class);
    }

    private LotBinding binding(Long id) {
        Instant time = Instant.parse("2026-10-01T00:00:00Z");
        return LotBinding.builder().id(id).companyId(137L).lotCatalogId(id + 50)
                .itemId(10L).siteId(20L).warehouseId(30L).bindingLevel("WAREHOUSE")
                .firstSourceType("GR").firstHeaderId(90L).firstTransactionId(80L)
                .firstUsedAt(time).lastUsedAt(time).state("ACTIVE").status(1)
                .createBy("tester").createDate(time).modifiedDate(time).build();
    }
}
