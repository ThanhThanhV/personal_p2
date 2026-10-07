package com.xdp.inv.job.service.business;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDate;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class PartitionMaintenanceServiceTest {

    @Test
    void existingReadyPartitionDoesNotExecuteDdlOrAdvisoryLock() {
        JdbcTemplate jdbcTemplate = mock(JdbcTemplate.class);
        PartitionMaintenanceService service = new PartitionMaintenanceService(jdbcTemplate);
        ReflectionTestUtils.setField(service, "dbSchema", "scm_inv_service");

        when(jdbcTemplate.queryForObject(
                anyString(), eq(Integer.class),
                eq("scm_inv_service"), eq("warehouse_monthly_summary"),
                eq("warehouse_monthly_summary_2026_01")))
                .thenReturn(1);
        when(jdbcTemplate.queryForObject(
                anyString(), eq(Boolean.class),
                eq("scm_inv_service"), eq("warehouse_monthly_summary_2026_01")))
                .thenReturn(true);

        service.createWarehouseMonthlySummaryPartition(LocalDate.of(2026, 1, 1));

        verify(jdbcTemplate, never()).execute(anyString());
        verify(jdbcTemplate, never()).queryForObject(
                anyString(), eq(Integer.class), eq("scm_inv_service.warehouse_monthly_summary:partition-maintenance"));
    }
}
