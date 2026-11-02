package com.xdp.inv.migrate.service.inventory;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class InventoryWorkspaceValidatorTest {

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
