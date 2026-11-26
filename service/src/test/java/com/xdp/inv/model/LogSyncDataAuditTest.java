package com.xdp.inv.model;

import com.xdp.inv.service.workflow.support.RequestContextScope;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class LogSyncDataAuditTest {
    @Test
    void factoryUsesSystemAndCurrentTimeWhenRequestAuditIsMissing() {
        RequestContext context = RequestContext.builder().companyId(137L).requester(" ").requestTime(null).build();
        Instant before = Instant.now();

        LogSyncData log = LogSyncData.of(context, "GI-1", "approve", "GI", "ERROR");

        assertThat(log.getCreateDate()).isBetween(before, Instant.now());
        assertThat(log.getModifiedDate()).isEqualTo(log.getCreateDate());
        assertThat(log.getCreateBy()).isEqualTo("system");
        assertThat(log.getUpdateBy()).isEqualTo("system");
        assertThat(log.getVersion()).isNull();
    }

    @Test
    void persistCallbackPreservesRequestAuditInsteadOfUsingAnUnrelatedThread() {
        Instant created = Instant.parse("2026-11-20T01:00:00Z");
        Instant completed = created.plusSeconds(3);
        RequestContext context = RequestContext.builder().companyId(137L).requester("approver")
                .requestTime(created).build();
        LogSyncData log = LogSyncData.of(context, "GI-1", "approve", "GI", "ERROR");
        log.setModifiedDate(completed);
        log.setUpdateBy("finisher");
        log.setStatus(0);
        RequestContext stale = RequestContext.builder().companyId(999L).requester("other-user")
                .requestTime(created.minusSeconds(600)).build();

        try (RequestContextScope ignored = RequestContextScope.open(stale)) {
            log.preCreate();
            assertThat(RequestContext.current().getRequester()).isEqualTo("other-user");
        }

        assertThat(log.getCompanyId()).isEqualTo(137L);
        assertThat(log.getCreateDate()).isEqualTo(created);
        assertThat(log.getModifiedDate()).isEqualTo(completed);
        assertThat(log.getCreateBy()).isEqualTo("approver");
        assertThat(log.getUpdateBy()).isEqualTo("finisher");
        assertThat(log.getStatus()).isZero();
        assertThat(log.getVersion()).isNull();
    }

    @Test
    void builderWithoutRequestContextUsesExecutionDatesAndKnownActor() {
        Instant started = Instant.parse("2026-11-20T01:00:00Z");
        LogSyncData log = LogSyncData.builder().startDate(started).endDate(started.plusSeconds(5))
                .updateBy("job-user").build();

        log.preCreate();

        assertThat(log.getCreateDate()).isEqualTo(started);
        assertThat(log.getModifiedDate()).isEqualTo(started.plusSeconds(5));
        assertThat(log.getCreateBy()).isEqualTo("job-user");
        assertThat(log.getUpdateBy()).isEqualTo("job-user");
        assertThat(log.getStatus()).isEqualTo(1);
    }
}
