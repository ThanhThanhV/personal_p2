package com.xdp.inv.report.inventory_alert;

import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRequest;
import com.xdp.inv.report.inventory_alert.repository.InventoryAlertReportRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryAlertReportRepositoryTest {

    @SuppressWarnings("unchecked")
    @Test
    void pageDataUsesOneDatabaseStatement() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        InventoryAlertReportRepository repository = new InventoryAlertReportRepository(jdbc);
        ReflectionTestUtils.setField(repository, "schema", "scm_inv_service");

        var result = repository.search(10L, LocalDate.of(2026, 7, 1),
                Instant.parse("2026-08-01T00:00:00Z"), Instant.parse("2026-08-22T00:00:00Z"),
                new InventoryAlertReportRequest(), 0, 50);

        assertThat(result.rows()).isEmpty();
        verify(jdbc, times(1)).query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class));
    }
}
