package com.xdp.inv.report.inventory_alert;

import com.xdp.inv.report.inventory_alert.dto.InventoryAlertReportRequest;
import com.xdp.inv.report.inventory_alert.repository.InventoryAlertReportRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.ResultSet;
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

    @Test
    @SuppressWarnings("unchecked")
    void rawAlertKeepsStrictThresholdAndRatePrecedenceAndDoesNotReadNames() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        InventoryAlertReportRepository repository = new InventoryAlertReportRepository(jdbc);
        ReflectionTestUtils.setField(repository, "schema", "scm_inv_service");
        ResultSet rows = mock(ResultSet.class);
        when(rows.getInt("row_no")).thenReturn(21);
        when(rows.getLong(anyString())).thenReturn(1L);
        when(rows.getString(anyString())).thenAnswer(call -> {
            assertThat((String) call.getArgument(0)).isEqualTo("unit");
            return "EA";
        });
        when(rows.getBigDecimal(anyString())).thenReturn(new BigDecimal("1.123456789012"));
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenAnswer(call -> {
            NamedParameterUtils.buildValueArray(NamedParameterUtils.parseSqlStatement(call.getArgument(0)),
                    call.getArgument(1), null);
            String sql = ((String) call.getArgument(0)).replaceAll("(?s)/\\*.*?\\*/", "");
            assertThat(sql).contains("FROM md_items i", "FROM md_exchanges exchange", "i.status = 1",
                            "UPPER(i.goods_group_code)", "quantity < minimum_quantity", "quantity > maximum_quantity",
                            "WHEN direct_rate.rate > 0 THEN direct_rate.rate", "WHEN reverse_rate.rate > 0 THEN 1 / reverse_rate.rate",
                            "ORDER BY exchange.modified_date DESC NULLS LAST, exchange.id DESC",
                            "ROW_NUMBER() OVER (ORDER BY UPPER(item_code), item_id, UPPER(unit))", "LIMIT :limit OFFSET :offset")
                    .doesNotContain("scm_inv_service.item ", "scm_inv_service.item_exchange ", "scm_inv_service.category ",
                            "scm_inv_service.site ", "scm_inv_service.warehouse ", "item_name", "CAST(NULL");
            RowMapper<Object> mapper = call.getArgument(2);
            return List.of(mapper.mapRow(rows, 0));
        });

        InventoryAlertReportRepository.AlertPage result = repository.search(10L, LocalDate.of(2026, 7, 1),
                Instant.parse("2026-08-01T00:00:00Z"), Instant.parse("2026-08-22T00:00:00Z"),
                new InventoryAlertReportRequest(), 1, 20, "[]", "[]");

        assertThat(result.rows().getFirst().itemCode()).isNull();
        assertThat(result.rows().getFirst().quantity()).isEqualByComparingTo("1.123456789012");
    }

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
                new InventoryAlertReportRequest(), 0, 50, "[]", "[]");

        assertThat(result.rows()).isEmpty();
        verify(jdbc, times(1)).query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class));
    }
}
