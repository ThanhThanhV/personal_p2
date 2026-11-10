package com.xdp.inv.report.inventory;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.repository.InventoryBalanceReportCustomRepo;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Instant;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.util.Set;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;
import static org.mockito.Answers.RETURNS_DEFAULTS;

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
                Instant.parse("2026-08-17T00:00:00Z"), new InventoryBalanceReportRequest(), "[]");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(1)).query(sql.capture(), any(MapSqlParameterSource.class), any(RowMapper.class));
        String runnable = sql.getValue().substring(sql.getValue().indexOf("*/") + 2);
        assertThat(runnable)
                .contains("WITH report_params AS", "month_series AS", "qty_raw AS",
                        "amount_raw AS", "checkpoint AS")
                .contains("item_warehouse_history", "lot_history", "warehouse_monthly_summary")
                .contains("ih.transaction = 'TRANSFER'")
                .contains("COALESCE(it.pricing_method, item.pricing_method)")
                .contains("lt.unit_cost_at_time", "lt.standard_cost")
                .contains("NOT IN ('SPLIT', 'MERGE', 'TRANSFER')")
                .contains("cancel_pair.transaction = 'GI'")
                .contains("jsonb_to_recordset(CAST(:catalog AS jsonb))")
                .contains("COALESCE(lt.standard_cost, it.standard_cost, i.standard_cost)")
                .doesNotContain("scm_inv_service.item ", "scm_inv_service.site ", "scm_inv_service.warehouse ",
                        "scm_inv_service.warehouse_location ", "scm_inv_service.category ")
                .doesNotContain("{qtySql}", "{amountSql}");
        ArgumentCaptor<MapSqlParameterSource> parameters = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc).query(anyString(), parameters.capture(), any(RowMapper.class));
        NamedParameterUtils.buildValueArray(NamedParameterUtils.parseSqlStatement(sql.getValue()), parameters.getValue(), null);
        assertThat(parameters.getValue().getValue("checkpointMonth")).isEqualTo(LocalDate.of(2025, 12, 1));
        assertThat(parameters.getValue().getValue("catalog")).isEqualTo("[]");
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void mapsOnlyPersistedDimensionsAndAmountsAndBindsCandidateSources() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        Set<String> columns = Set.of("site_id", "warehouse_id", "location_type", "location_id", "item_id", "unit",
                "month_date", "opening_qty", "opening_amount", "import_qty", "wac_export_qty", "fixed_export_qty",
                "import_amount", "fixed_export_amount", "data_closed_at", "source_last_modified_at", "checkpoint_present");
        ResultSet result = mock(ResultSet.class, withSettings().defaultAnswer(call -> {
            if (call.getArguments().length > 0 && call.getArgument(0) instanceof String column && !columns.contains(column)) {
                throw new AssertionError("Row mapper must not read removed MD column " + column);
            }
            return RETURNS_DEFAULTS.answer(call);
        }));
        when(result.getLong("item_id")).thenReturn(30L);
        when(result.getBigDecimal("opening_amount")).thenReturn(new BigDecimal("123.123456789012345"));
        when(result.getObject("month_date", LocalDate.class)).thenReturn(LocalDate.of(2026, 8, 1));
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(call -> List.of(((RowMapper) call.getArgument(2)).mapRow(result, 0)));
        when(jdbc.queryForList(anyString(), any(MapSqlParameterSource.class), eq(Long.class)))
                .thenReturn(List.of(30L));
        InventoryBalanceReportCustomRepo repository = new InventoryBalanceReportCustomRepo(jdbc);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        InventoryBalanceReportRequest request = new InventoryBalanceReportRequest();

        assertThat(repository.findItemIds(1L, LocalDate.of(2026, 8, 1), LocalDate.of(2026, 9, 1),
                Instant.parse("2026-10-01T00:00:00Z"), request)).containsExactly(30L);
        InventoryBalanceReportCustomRepo.ReportDataset dataset = repository.searchReportDataset(1L,
                LocalDate.of(2026, 8, 1), LocalDate.of(2026, 9, 1), Instant.parse("2026-10-01T00:00:00Z"), request, "[]");

        assertThat(dataset.rows()).singleElement().satisfies(row -> {
            assertThat(row.openingAmount()).isEqualByComparingTo("123.123456789012345");
            assertThat(row.dimensions().itemId()).isEqualTo(30L);
            assertThat(row.dimensions().itemCode()).isNull();
        });
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> parameters = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc).queryForList(sql.capture(), parameters.capture(), eq(Long.class));
        NamedParameterUtils.buildValueArray(NamedParameterUtils.parseSqlStatement(sql.getValue()), parameters.getValue(), null);
        assertThat(sql.getValue()).contains("warehouse_monthly_summary", "item_warehouse_history", "inv_transaction", "lot_transaction", "lot_history")
                .doesNotContain("scm_inv_service.item ");
    }
}
