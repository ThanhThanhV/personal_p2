package com.xdp.inv.report.inventory;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.repository.InventoryBalanceReportCustomRepo;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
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

class InventoryBalanceRealtimeSingleQueryTest {

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void realtimeDatasetIsLoadedWithExactlyOneSqlStatement() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        InventoryBalanceReportCustomRepo repository = new InventoryBalanceReportCustomRepo(jdbc);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

        repository.searchReportDataset(8399534749773824L,
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 8, 1),
                Instant.parse("2026-08-17T00:00:00Z"), new InventoryBalanceReportRequest());

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(1)).query(sql.capture(), any(MapSqlParameterSource.class), any(RowMapper.class));
        assertThat(sql.getValue())
                .contains("WITH report_params AS", "month_series AS", "qty_raw AS",
                        "amount_raw AS", "checkpoint AS")
                .contains("item_warehouse_history", "lot_history", "warehouse_monthly_summary")
                .contains("ih.transaction IN ('TRN', 'TRANSFER')")
                .contains("COALESCE(it.pricing_method, item.pricing_method)")
                .contains("lt.unit_cost_at_time", "lt.standard_cost")
                .contains("NOT IN ('SPLIT', 'MERGE', 'TRN', 'TRANSFER')")
                .contains("cancel_pair.transaction = 'GI'")
                .contains("siteCodes", "warehouseCodes", "locationCodes", "itemCodes")
                .contains("goodsTypeCodes", "goodsGroupCodes", "pricingMethods", "keywordPattern")
                .doesNotContain("{qtySql}", "{amountSql}");
    }
}
