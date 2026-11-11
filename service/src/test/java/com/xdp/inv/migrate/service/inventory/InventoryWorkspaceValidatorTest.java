package com.xdp.inv.migrate.service.inventory;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryWorkspaceValidatorTest {

    @Test
    void allRuleDetailsAreEnrichedTogetherAfterSqlWithoutChangingCountsOrAmounts() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForList(contains("inventory_workspace_checks"), anyMap())).thenReturn(List.of(
                Map.of("check_index", 0, "detail", """
                        {"total_count":8,"item_id":10,"row_id":1,"available":-0.123456789012}
                        """),
                Map.of("check_index", 2, "detail", """
                        {"total_count":2,"item_id":11,"history_id":2,"quantity":9007199254740993.123456789012}
                        """)));
        AtomicInteger batches = new AtomicInteger();

        Map<String, Object> report = new InventoryWorkspaceValidator(jdbc).inspect(137L,
                Set.of("LOT"), 1, null, rows -> {
                    batches.incrementAndGet();
                    assertThat(rows).extracting(row -> row.get("item_id")).containsExactly(10L, 11L);
                    List<Map<String, Object>> result = new ArrayList<>();
                    for (Map<String, Object> row : rows) {
                        Map<String, Object> value = new LinkedHashMap<>(row);
                        value.put("item_code", "MD-" + row.get("item_id"));
                        result.add(value);
                    }
                    return result;
                });

        assertThat(batches).hasValue(1);
        assertThat(report).containsEntry("totalErrors", 10L).containsEntry("readyToMerge", false);
        List<?> issues = (List<?>) report.get("issues");
        Map<?, ?> first = (Map<?, ?>) ((List<?>) ((Map<?, ?>) issues.getFirst()).get("details")).getFirst();
        Map<?, ?> second = (Map<?, ?>) ((List<?>) ((Map<?, ?>) issues.get(1)).get("details")).getFirst();
        assertThat(first.get("item_code")).isEqualTo("MD-10");
        assertThat(second.get("item_code")).isEqualTo("MD-11");
        assertThat((BigDecimal) first.get("available")).isEqualByComparingTo("-0.123456789012");
        assertThat((BigDecimal) second.get("quantity"))
                .isEqualByComparingTo("9007199254740993.123456789012");
        verify(jdbc).queryForList(argThat(sql ->
                !sql.contains("scm_inv_service.item ") && !sql.contains("i.code")), anyMap());
    }

    @Test
    void allPairsUseOneStatementAndPreserveRuleCountsAndExactAmounts() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.queryForList(contains("inventory_workspace_checks"), anyMap())).thenReturn(List.of(
                Map.of("check_index", 1, "detail", """
                        {"total_count":3,"row_id":9007199254740993,"available":-0.123456789012,
                         "header_code":"GR-1","item_code":"ITEM"}
                        """)));

        Map<String, Object> report = new InventoryWorkspaceValidator(jdbc).inspect(137L,
                Set.of("LOT"), 1, null);

        verify(jdbc, times(1)).queryForList(anyString(), anyMap());
        assertThat(report).containsEntry("totalErrors", 3L).containsEntry("readyToMerge", false);
        List<?> issues = (List<?>) report.get("issues");
        Map<?, ?> issue = (Map<?, ?>) issues.getFirst();
        assertThat(issue.get("rule")).isEqualTo("HISTORY_BALANCE");
        assertThat(issue.get("truncated")).isEqualTo(true);
        Map<?, ?> detail = (Map<?, ?>) ((List<?>) issue.get("details")).getFirst();
        assertThat(detail.get("row_id")).isEqualTo(9007199254740993L);
        assertThat((BigDecimal) detail.get("available")).isEqualByComparingTo("-0.123456789012");
    }
}
