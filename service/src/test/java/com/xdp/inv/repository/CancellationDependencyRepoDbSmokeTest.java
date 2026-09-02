package com.xdp.inv.repository;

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
import org.springframework.data.jpa.repository.support.JpaRepositoryFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** Khởi tạo Spring Data repository và chạy native query thật nhưng chỉ đọc DB. */
@DataJpaTest(properties = {
        "spring.jpa.hibernate.ddl-auto=none",
        "spring.flyway.enabled=false",
        "spring.jpa.properties.hibernate.default_schema=scm_inv_service",
        "spring.data.jpa.repositories.enabled=false"
})
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(readOnly = true)
@EnabledIfEnvironmentVariable(named = "CANCEL_DOCUMENT_BETA_DB_TEST", matches = "true")
class CancellationDependencyRepoDbSmokeTest {

    @Autowired
    CancellationDependencyRepo dependencyRepo;

    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackages = "com.xdp.inv")
    static class TestApplication {
        @Bean
        CancellationDependencyRepo cancellationDependencyRepo(EntityManager entityManager) {
            return new JpaRepositoryFactory(entityManager)
                    .getRepository(CancellationDependencyRepo.class);
        }
    }

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> System.getenv("AUDIT_DB_URL"));
        registry.add("spring.datasource.username", () -> System.getenv("AUDIT_DB_USER"));
        registry.add("spring.datasource.password", () -> System.getenv("AUDIT_DB_PASSWORD"));
        registry.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
    }

    @Test
    void createsRepositoryAndExecutesDependencyQueryAgainstCurrentSchema() {
        assertThat(dependencyRepo.findUnsafeGiDownstreamMovements(
                Long.parseLong(System.getenv("AUDIT_CID")), Set.of("__NO_SUCH_GI__")))
                .isEmpty();
    }
}
