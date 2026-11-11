package com.xdp.inv.repository;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.repository.custom.SerialQueryCustomRepo;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.Bean;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** Read-only PostgreSQL smoke coverage for manual-lot and serial query surfaces. */
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false",
        "spring.data.jpa.repositories.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("dev")
@Transactional(readOnly = true)
@EnabledIfEnvironmentVariable(named = "LOT_SERIAL_QUERY_DB_TEST", matches = "true")
class LotSerialPostgresDevSmokeTest {

    private static final long COMPANY_ID = 137L;

    @Autowired LotCatalogRepo lotCatalogRepo;
    @Autowired LotBindingRepo lotBindingRepo;
    @Autowired InvTransactionRepo invTransactionRepo;
    @Autowired SerialRepo serialRepo;
    @Autowired SerialTransactionRepo serialTransactionRepo;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired NamedParameterJdbcTemplate namedJdbcTemplate;

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    static class TestApplication {

        @Bean LotCatalogRepo lotCatalogRepo(jakarta.persistence.EntityManager em) {
            return new JpaRepositoryFactory(em).getRepository(LotCatalogRepo.class);
        }

        @Bean LotBindingRepo lotBindingRepo(jakarta.persistence.EntityManager em) {
            return new JpaRepositoryFactory(em).getRepository(LotBindingRepo.class);
        }

        @Bean InvTransactionRepo invTransactionRepo(jakarta.persistence.EntityManager em) {
            return new JpaRepositoryFactory(em).getRepository(InvTransactionRepo.class);
        }

        @Bean SerialRepo serialRepo(jakarta.persistence.EntityManager em) {
            return new JpaRepositoryFactory(em).getRepository(SerialRepo.class);
        }

        @Bean SerialTransactionRepo serialTransactionRepo(jakarta.persistence.EntityManager em) {
            return new JpaRepositoryFactory(em).getRepository(SerialTransactionRepo.class);
        }
    }

    @Test
    void lotCatalogSearchEligibleAndExactBindingQueriesExecute() {
        assertThatCode(() -> lotCatalogRepo.search(
                COMPANY_ID, false, "", false, List.of(-1), PageRequest.of(0, 1))
                .getTotalElements()).doesNotThrowAnyException();
        assertThatCode(() -> lotCatalogRepo.search(
                COMPANY_ID, true, "LOT", true, List.of(0, 1), PageRequest.of(0, 1))
                .getTotalElements()).doesNotThrowAnyException();

        List<Map<String, Object>> dimensions = jdbcTemplate.queryForList("""
                SELECT item_id, site_id, warehouse_id, location_id
                FROM scm_inv_service.inv_transaction
                WHERE company_id = ? AND item_id IS NOT NULL AND site_id IS NOT NULL
                  AND warehouse_id IS NOT NULL
                ORDER BY create_date DESC NULLS LAST
                LIMIT 1
                """, COMPANY_ID);
        Assumptions.assumeFalse(dimensions.isEmpty(), "company has no inventory transaction dimensions");
        Map<String, Object> row = dimensions.getFirst();
        long itemId = ((Number) row.get("item_id")).longValue();
        long siteId = ((Number) row.get("site_id")).longValue();
        long warehouseId = ((Number) row.get("warehouse_id")).longValue();
        Long locationId = row.get("location_id") instanceof Number value ? value.longValue() : null;

        assertThatCode(() -> lotCatalogRepo.findEligible(
                COMPANY_ID, itemId, siteId, warehouseId, null, Instant.now()))
                .doesNotThrowAnyException();
        assertThatCode(() -> lotCatalogRepo.findEligible(
                COMPANY_ID, itemId, siteId, warehouseId,
                locationId != null ? locationId : -1L, Instant.now()))
                .doesNotThrowAnyException();
        assertThatCode(() -> lotBindingRepo.findExactActive(
                COMPANY_ID, -1L, itemId, siteId, warehouseId, null, "WAREHOUSE"))
                .doesNotThrowAnyException();
    }

    @Test
    void transactionHeaderLotAndSerialProjectionsExecuteAndReturnNonNullPolicies() {
        List<Long> headerIds = jdbcTemplate.queryForList("""
                SELECT h.id
                FROM scm_inv_service.inv_header h
                WHERE h.company_id = ?
                  AND EXISTS (
                      SELECT 1 FROM scm_inv_service.inv_transaction t
                      WHERE t.company_id = h.company_id AND t.inv_header_id = h.id)
                ORDER BY h.create_date DESC NULLS LAST
                LIMIT 1
                """, Long.class, COMPANY_ID);
        Assumptions.assumeFalse(headerIds.isEmpty(), "company has no inventory header with transactions");
        long headerId = headerIds.getFirst();

        Set<Long> itemIds = invTransactionRepo.findItemIdsByHeader(COMPANY_ID, headerId);
        var page = invTransactionRepo.findByCompanyIdAndInvHeader(
                COMPANY_ID, headerId, itemIds, PageRequest.of(0, 20));
        assertThat(page.getTotalElements()).isPositive();
        assertThat(page.getContent()).allSatisfy(row -> {
            assertThat(row.getLotManaged()).isNotNull();
            assertThat(row.getUseManualLot()).isNotNull();
            assertThat(row.getItemSerialRequired()).isNull();
            assertThat(row.getItemSerialSupplierRequired()).isNull();
        });

        assertThatCode(() -> {
            try (Stream<?> rows = invTransactionRepo.findByCompanyIdAndInvHeader(
                    COMPANY_ID, headerId, itemIds)) {
                rows.findFirst();
            }
        }).doesNotThrowAnyException();
        assertThatCode(() -> {
            try (Stream<?> rows = invTransactionRepo.getByHeaders(COMPANY_ID, Set.of(headerId))) {
                rows.findFirst();
            }
        }).doesNotThrowAnyException();
    }

    @Test
    void serialScreenAndNativeLookupQueriesExecute() {
        SerialQueryCustomRepo customRepo = new SerialQueryCustomRepo(namedJdbcTemplate);
        ReflectionTestUtils.setField(customRepo, "dbSchema", "scm_inv_service");

        assertThatCode(() -> customRepo.search(
                COMPANY_ID, new SerialFilter(), PageRequest.of(0, 1)).getTotalElements())
                .doesNotThrowAnyException();
        assertThatCode(() -> customRepo.search(
                COMPANY_ID, SerialFilter.builder().keyword("SN").build(), PageRequest.of(0, 1))
                .getTotalElements()).doesNotThrowAnyException();
        assertThatCode(() -> customRepo.searchByHeader(
                COMPANY_ID, new SerialFilter(), PageRequest.of(0, 1)).getTotalElements())
                .doesNotThrowAnyException();
        assertThatCode(() -> customRepo.searchByHeader(
                COMPANY_ID, SerialFilter.builder().keyword("GR").build(), PageRequest.of(0, 1))
                .getTotalElements()).doesNotThrowAnyException();

        assertThatCode(() -> serialRepo.findExistingSerialCodes(
                COMPANY_ID, -1L, new String[]{"__NONE__"}, "DRAFT"))
                .doesNotThrowAnyException();
        assertThatCode(() -> serialTransactionRepo.findLatestActiveBySerialIds(
                COMPANY_ID, Set.of(-1L), "ACTIVE")).doesNotThrowAnyException();

        List<Long> serialIds = jdbcTemplate.queryForList("""
                SELECT id FROM scm_inv_service.serial
                WHERE company_id = ? ORDER BY create_date DESC NULLS LAST LIMIT 1
                """, Long.class, COMPANY_ID);
        if (!serialIds.isEmpty()) {
            long serialId = serialIds.getFirst();
            assertThatCode(() -> serialRepo.findDetailsView(COMPANY_ID, serialId))
                    .doesNotThrowAnyException();
            assertThatCode(() -> serialTransactionRepo.getTransactionBySerialId(COMPANY_ID, serialId))
                    .doesNotThrowAnyException();
        }
    }
}
