package com.xdp.inv.report.item_history;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRequest;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportSort;
import com.xdp.inv.report.item_history.repository.ItemHistoryReportCustomRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class ItemHistoryReportCustomRepositoryTest {
    @SuppressWarnings("unchecked")
    @Test
    void searchUsesExactlyOneDatabaseStatement() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenReturn(List.of());
        ItemHistoryReportCustomRepository repository = new ItemHistoryReportCustomRepository(jdbc, new ObjectMapper());
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

        var result = repository.search(8399534749773824L, new ItemHistoryReportRequest(),
                0, 50, ItemHistoryReportSort.TRANSACTION_DATE, "DESC");

        assertThat(result.rows()).isEmpty();
        assertThat(result.totalElements()).isZero();
        verify(jdbc, times(1)).query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class));
    }

    @SuppressWarnings("unchecked")
    @Test
    void transferV2ProducesSourceAndTargetHistoryRows() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenReturn(List.of());
        ItemHistoryReportCustomRepository repository = new ItemHistoryReportCustomRepository(jdbc, new ObjectMapper());
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

        repository.search(100L, new ItemHistoryReportRequest(), 0, 50,
                ItemHistoryReportSort.TRANSACTION_DATE, "DESC");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(MapSqlParameterSource.class), any(RowMapper.class));
        assertThat(sql.getValue())
                .contains("ih.transaction IN ('TRN', 'TRANSFER')")
                .contains("UPPER(lt.ref_type) = 'SOURCE'")
                .contains("lt.status <> 0");
    }
}
