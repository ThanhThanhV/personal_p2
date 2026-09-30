package com.xdp.inv.repository;

import com.xdp.scm_inv.sdk.dto.WarehouseReferenceDTO;
import jakarta.persistence.EntityManager;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Đối chiếu truy vấn với dữ liệu PostgreSQL dev bằng giao dịch chỉ đọc. */
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false",
        "spring.data.jpa.repositories.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@ActiveProfiles("dev")
@Transactional(readOnly = true)
@EnabledIfEnvironmentVariable(named = "WAREHOUSE_REFERENCE_DB_TEST", matches = "true")
class WarehouseReferencePostgresDevSmokeTest {

    private static final long COMPANY_ID = 137L;
    private static final PageRequest LIMIT = PageRequest.of(0, 401);

    @Autowired EntityManager entityManager;
    @Autowired WarehouseRepo repo;

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    static class TestApplication {
        @Bean
        WarehouseRepo warehouseRepo(EntityManager entityManager) {
            return new JpaRepositoryFactory(entityManager).getRepository(WarehouseRepo.class);
        }
    }

    @Test
    void resolvesRealLocationByIdAndCodeWithCorrectSiteAndWarehouse() {
        entityManager.createNativeQuery("SET TRANSACTION READ ONLY").executeUpdate();
        @SuppressWarnings("unchecked")
        List<Object[]> samples = entityManager.createNativeQuery("""
                SELECT s.id, s.code, s.name, w.id, w.code, w.name, l.id, l.code, l.name
                FROM scm_inv_service.warehouse_location l
                JOIN scm_inv_service.warehouse w ON w.id = l.warehouse_id AND w.company_id = l.company_id
                JOIN scm_inv_service.site s ON s.id = w.site_id AND s.company_id = w.company_id
                WHERE l.company_id = :cid AND l.code IS NOT NULL
                ORDER BY l.id
                LIMIT 1
                """).setParameter("cid", COMPANY_ID).getResultList();
        assertThat(samples).as("Công ty 137 có vị trí kho để đối chiếu").isNotEmpty();
        Object[] sample = samples.getFirst();
        long locationId = ((Number) sample[6]).longValue();
        String locationCode = (String) sample[7];
        long siteId = ((Number) sample[0]).longValue();
        WarehouseReferenceDTO expected = new WarehouseReferenceDTO(
                siteId, (String) sample[1], (String) sample[2],
                ((Number) sample[3]).longValue(), (String) sample[4], (String) sample[5],
                locationId, locationCode, (String) sample[8]);

        assertThat(repo.findWarehouseSiteLocations(COMPANY_ID, "system", Set.of(siteId),
                Set.of(locationId), Set.of("#"), false, LIMIT))
                .contains(expected);
        assertThat(repo.findWarehouseSiteLocations(COMPANY_ID, "system", Set.of(-1L),
                Set.of(-1L), Set.of(locationCode), false, LIMIT))
                .contains(expected);

        @SuppressWarnings("unchecked")
        List<String> admins = entityManager.createNativeQuery("""
                SELECT involve_id FROM scm_inv_service.involve
                WHERE company_id = :cid AND entity = 'Site' AND entity_id = :siteId AND role = 'admin'
                ORDER BY id LIMIT 1
                """).setParameter("cid", COMPANY_ID).setParameter("siteId", siteId).getResultList();
        if (!admins.isEmpty()) {
            assertThat(repo.findWarehouseSiteLocations(COMPANY_ID, admins.getFirst(), Set.of(siteId),
                    Set.of(locationId), Set.of("#"), true, LIMIT))
                    .contains(expected);
        }
    }
}