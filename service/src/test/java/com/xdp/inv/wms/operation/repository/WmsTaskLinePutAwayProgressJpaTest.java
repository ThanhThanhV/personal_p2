package com.xdp.inv.wms.operation.repository;

import org.junit.jupiter.api.Disabled;

import com.xdp.inv.wms.operation.dto.projection.PutAwayProgressProjection;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.SpringBootConfiguration;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.persistence.autoconfigure.EntityScan;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.data.jpa.repository.config.EnableJpaRepositories;
import org.springframework.test.context.TestPropertySource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:putaway_progress;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;INIT=CREATE SCHEMA IF NOT EXISTS scm_inv_service",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        // H2 in-memory starts empty; create only, never issue DROP at startup/shutdown.
        "spring.jpa.hibernate.ddl-auto=create-only",
        "spring.flyway.enabled=false"
})
@Disabled("Khong chay test DB trong RAM; can thiet ke lai voi DB test rieng truoc khi bat lai")
class WmsTaskLinePutAwayProgressJpaTest {

    @Configuration(proxyBeanMethods = false)
    @SpringBootConfiguration
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = {WmsTask.class, WmsTaskLine.class})
    @EnableJpaRepositories(
            basePackages = "com.xdp.inv.wms.operation.repository",
            includeFilters = @ComponentScan.Filter(
                    type = FilterType.ASSIGNABLE_TYPE,
                    classes = WmsTaskLineRepo.class
            ),
            excludeFilters = @ComponentScan.Filter(
                    type = FilterType.REGEX,
                    pattern = "com\\.xdp\\.inv\\.wms\\.operation\\.repository\\.(?!WmsTaskLineRepo).*"
            )
    )
    static class TestApplication {
    }

    @Autowired
    private EntityManager entityManager;

    @Autowired
    private WmsTaskLineRepo taskLineRepo;

    @Test
    void queryRunsAndExcludesCancelledAndOtherTenantTasks() {
        persistTask(1L, 100L, ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
        persistLine(1L, 100L, 5001L, "10", "8",
                ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());

        persistTask(1L, 101L, ApplicationConstants.STATUS_CANCELLED,
                ApplicationConstants.WmsTaskState.CANCELLED.getCode());
        persistLine(1L, 101L, 5001L, "5", "5",
                ApplicationConstants.WmsTaskState.COMPLETED.getCode());

        persistTask(2L, 102L, ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsTaskState.COMPLETED.getCode());
        persistLine(2L, 102L, 5001L, "7", "7",
                ApplicationConstants.WmsTaskState.COMPLETED.getCode());
        entityManager.flush();

        List<PutAwayProgressProjection> result;
        try (Stream<PutAwayProgressProjection> stream =
                     taskLineRepo.sumPutAwayProgressByReferenceIds(
                             1L,
                             ApplicationConstants.WmsTaskType.PUT_AWAY.getCode(),
                             Set.of(
                                     ApplicationConstants.STATUS_REJECTED,
                                     ApplicationConstants.STATUS_CANCELLED
                             ),
                             ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                             Set.of(5001L)
                     )) {
            result = stream.toList();
        }

        assertThat(result).hasSize(1);
        assertThat(result.getFirst().getRefId()).isEqualTo(5001L);
        assertThat(result.getFirst().getPlannedQuantity()).isEqualByComparingTo("10");
        assertThat(result.getFirst().getExecutedQuantity()).isEqualByComparingTo("8");
    }

    private void persistTask(Long companyId, Long id, Integer status, String state) {
        entityManager.persist(WmsTask.builder()
                .id(id)
                .companyId(companyId)
                .code("PUT-" + id)
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .state(state)
                .status(status)
                .build());
    }

    private void persistLine(
            Long companyId,
            Long taskId,
            Long refId,
            String planned,
            String executed,
            String state
    ) {
        entityManager.persist(WmsTaskLine.builder()
                .companyId(companyId)
                .taskId(taskId)
                .quantity(new BigDecimal(planned))
                .executedQuantity(new BigDecimal(executed))
                .unit("EA")
                .refType(ApplicationConstants.WmsRefType.GR.getCode())
                .refId(refId)
                .state(state)
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build());
    }
}
