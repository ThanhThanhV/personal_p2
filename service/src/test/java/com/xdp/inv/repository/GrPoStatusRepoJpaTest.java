package com.xdp.inv.repository;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.ContextConfiguration;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@ContextConfiguration(initializers = GrPoStatusRepoJpaTest.SafeDatabase.class)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:gr_po_status;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service_h2",
        "spring.datasource.driver-class-name=org.h2.Driver", "spring.datasource.username=sa", "spring.datasource.password=",
        "spring.jpa.properties.hibernate.default_schema=scm_inv_service_h2",
        "spring.jpa.hibernate.ddl-auto=create-only", "spring.flyway.enabled=false", "TZ=Asia/Ho_Chi_Minh"
})
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class GrPoStatusRepoJpaTest {
    static class SafeDatabase implements ApplicationContextInitializer<ConfigurableApplicationContext> {
        @Override public void initialize(ConfigurableApplicationContext context) {
            var env = context.getEnvironment();
            // Kiểm tra trước khi Hibernate chạy DDL để fixture không chạm DB dùng chung.
            if (!env.getRequiredProperty("spring.datasource.url").startsWith("jdbc:h2:mem:")
                    || !"org.h2.Driver".equals(env.getProperty("spring.datasource.driver-class-name"))
                    || !"scm_inv_service_h2".equals(env.getProperty("spring.jpa.properties.hibernate.default_schema"))) {
                throw new IllegalStateException("GR-PO repository test requires isolated H2 schema");
            }
        }
    }
    @Configuration(proxyBeanMethods = false)
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    @EnableJpaRepositories(basePackages = "com.xdp.inv.repository",
            includeFilters = @ComponentScan.Filter(type = FilterType.ASSIGNABLE_TYPE, classes = InvTransactionRepo.class),
            excludeFilters = @ComponentScan.Filter(type = FilterType.REGEX,
                    pattern = "com\\.xdp\\.inv\\.repository\\.(?!InvTransactionRepo).*"))
    static class TestApplication { }

    @Autowired EntityManager em;
    @Autowired InvTransactionRepo repository;

    @Test
    void capNhatBatchDungTenantLifecycleKhongChamDisableVaPhieuKhac() {
        persist(100L, 137L, "GR-PO", null, 5);
        em.persist(line(101L, 100L, 137L, 0));
        persist(200L, 138L, "GR-PO", null, 5);
        persist(300L, 137L, "GR-DR", null, 5);
        persist(400L, 137L, "GR-PO", "DOCUMENT-CANCEL", 5);
        em.flush();
        em.clear();
        Instant now = Instant.parse("2026-10-01T00:00:00Z");
        assertThat(repository.synchronizeGrPoStatus(137L, 100L, 1, now, "test")).isZero();
        for (int status : new int[]{2, 3, 4, 5, 1}) {
            em.find(InvHeader.class, 100L).setStatus(status);
            assertThat(repository.synchronizeGrPoStatus(137L, 100L, status, now, "test")).isEqualTo(1);
            assertThat(repository.synchronizeGrPoStatus(137L, 100L, status, now, "test")).isZero();
            em.clear();
            assertThat(em.find(InvTransaction.class, 1100L).getStatus()).isEqualTo(status);
        }
        for (long id : new long[]{200L, 300L, 400L}) {
            assertThat(repository.synchronizeGrPoStatus(137L, id, 1, now, "test")).isZero();
        }
        em.clear();
        for (var entry : Map.of(101L, 0, 1200L, 5, 1300L, 5, 1400L, 5).entrySet()) {
            assertThat(em.find(InvTransaction.class, entry.getKey()).getStatus()).isEqualTo(entry.getValue());
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {3, 4})
    void phieuPendingHuyHoacTuChoiCapNhatTatCaDongTrongCungTransaction(int target) {
        persist(500L, 137L, "GR-PO", null, 2);
        em.persist(line(1501L, 500L, 137L, 2));
        em.persist(line(1502L, 500L, 137L, 0));
        persist(600L, 137L, "GR-PO", null, 2);
        em.flush();
        em.clear();

        em.find(InvHeader.class, 500L).setStatus(target);
        assertThat(repository.synchronizeGrPoStatus(137L, 500L, target,
                Instant.parse("2026-10-01T00:00:00Z"), "test")).isEqualTo(2);
        em.clear();
        assertThat(em.find(InvHeader.class, 500L).getStatus()).isEqualTo(target);
        assertThat(em.find(InvTransaction.class, 1500L).getStatus()).isEqualTo(target);
        assertThat(em.find(InvTransaction.class, 1501L).getStatus()).isEqualTo(target);
        assertThat(em.find(InvTransaction.class, 1502L).getStatus()).isZero();
        assertThat(em.find(InvTransaction.class, 1600L).getStatus()).isEqualTo(2);
    }

    private void persist(long id, long company, String transType, String refType, int status) {
        Instant date = Instant.parse("2026-10-01T00:00:00Z");
        em.persist(InvHeader.builder().id(id).companyId(company).code("GR-" + id)
                .transaction("GR").transType(transType).transCode("IN001").type("IN")
                .transDate(date).documentDate(date).currency("VND").exchangeRate(BigDecimal.ONE)
                .status(status).refType(refType).build());
        em.persist(line(id + 1000, id, company, status));
    }

    private InvTransaction line(long id, long header, long company, int status) {
        return InvTransaction.builder().id(id).companyId(company).invHeaderId(header)
                .itemId(1L).siteId(2L).warehouseId(3L).unit("KG").quantity(BigDecimal.ONE)
                .status(status).build();
    }
}
