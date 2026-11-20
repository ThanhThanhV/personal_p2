package com.xdp.inv.migrate.service.grpo;

import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;

class GrPoLogAuditTest {
    @Test
    void jdbcMigrationLogFillsMissingCreatorAndRequestTime() {
        GrPoMigrationService service = mock(GrPoMigrationService.class, CALLS_REAL_METHODS);
        RequestContext context = RequestContext.builder().companyId(137L).requester(" ").requestTime(null).build();
        Instant started = Instant.parse("2026-11-20T01:00:00Z");

        MapSqlParameterSource row = ReflectionTestUtils.invokeMethod(service, "buildLogSyncParams",
                context, "GR-1", 0, "error", null, Date.from(started), null);

        assertThat(row.getValue("createDate")).isEqualTo(started);
        assertThat(row.getValue("modifiedDate")).isNotNull();
        assertThat(row.getValue("createBy")).isEqualTo("system");
        assertThat(row.getValue("updateBy")).isEqualTo("system");
    }

    @Test
    void jdbcMigrationLogPreservesExplicitCreatorAndCreationTime() {
        GrPoMigrationService service = mock(GrPoMigrationService.class, CALLS_REAL_METHODS);
        Instant created = Instant.parse("2026-11-20T01:00:00Z");
        RequestContext context = RequestContext.builder().companyId(137L).requester("migration-user")
                .requestTime(created).build();

        MapSqlParameterSource row = ReflectionTestUtils.invokeMethod(service, "buildLogSyncParams",
                context, "GR-1", 1, null, null, Date.from(created), "source-user");

        assertThat(row.getValue("createDate")).isEqualTo(created);
        assertThat(row.getValue("createBy")).isEqualTo("source-user");
        assertThat(row.getValue("updateBy")).isEqualTo("source-user");
        assertThat((Instant) row.getValue("modifiedDate")).isAfterOrEqualTo(created);
    }
}
