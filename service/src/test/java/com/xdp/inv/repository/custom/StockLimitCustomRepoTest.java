package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StockLimitCustomRepoTest {

    @Test
    void stockReturnsEmptyWhenCodesOrWarehousesEmpty() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        StockLimitCustomRepo repo = new StockLimitCustomRepo(jdbc);
        RequestContext context = RequestContext.of(137L, "tester");

        assertThat(repo.stock(context, Set.of(), Set.of("S1"), Set.of("W1"))).isEmpty();
        assertThat(repo.stock(context, Set.of("A"), Set.of("S1"), Set.of())).isEmpty();
        assertThat(repo.stock(context, null, Set.of("S1"), Set.of("W1"))).isEmpty();
        assertThat(repo.stock(context, Set.of("A"), Set.of("S1"), null)).isEmpty();

        verifyNoInteractions(jdbc);
    }

    @Test
    void stockExecutesQueryWithParams() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        StockLimitCustomRepo repo = new StockLimitCustomRepo(jdbc);
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_test");
        RequestContext context = RequestContext.of(137L, "tester");

        BaseTransactionDTO expected = BaseTransactionDTO.builder()
                .itemCode("ITEM01").siteCode("SITE01").warehouseCode("WH01")
                .unit("EA").quantity(BigDecimal.TEN).build();

        when(jdbc.query(anyString(), anyMap(), any(RowMapper.class)))
                .thenReturn(List.of(expected));

        List<BaseTransactionDTO> actual = repo.stock(context, Set.of("ITEM01"), Set.of("SITE01"), Set.of("WH01"));

        assertThat(actual).containsExactly(expected);

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Map<String, Object>> paramsCaptor = ArgumentCaptor.forClass(Map.class);
        verify(jdbc).query(sqlCaptor.capture(), paramsCaptor.capture(), any(RowMapper.class));

        assertThat(sqlCaptor.getValue()).contains("scm_inv_test.item_warehouse");
        assertThat(sqlCaptor.getValue()).contains("AND s.code IN (:sites)");
        assertThat(paramsCaptor.getValue()).containsEntry("cid", 137L);
        assertThat(paramsCaptor.getValue().get("codes")).isEqualTo(Set.of("ITEM01"));
        assertThat(paramsCaptor.getValue().get("warehouses")).isEqualTo(Set.of("WH01"));
        assertThat(paramsCaptor.getValue().get("sites")).isEqualTo(Set.of("SITE01"));
    }

    @Test
    void documentLinesReturnsEmptyWhenHeaderIdNull() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        StockLimitCustomRepo repo = new StockLimitCustomRepo(jdbc);
        RequestContext context = RequestContext.of(137L, "tester");

        assertThat(repo.documentLines(context, null, false)).isEmpty();
        verifyNoInteractions(jdbc);
    }

    @Test
    void documentLinesDifferentiatesTransferAndRegularTransactions() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        StockLimitCustomRepo repo = new StockLimitCustomRepo(jdbc);
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_test");
        RequestContext context = RequestContext.of(137L, "tester");

        when(jdbc.query(anyString(), anyMap(), any(RowMapper.class))).thenReturn(List.of());

        repo.documentLines(context, 100L, false);

        ArgumentCaptor<String> regularSql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(regularSql.capture(), anyMap(), any(RowMapper.class));
        assertThat(regularSql.getValue()).contains("inv_transaction");
        assertThat(regularSql.getValue()).doesNotContain("lot_transaction");

        repo.documentLines(context, 101L, true);

        ArgumentCaptor<String> transferSql = ArgumentCaptor.forClass(String.class);
        verify(jdbc, org.mockito.Mockito.times(2)).query(transferSql.capture(), anyMap(), any(RowMapper.class));
        assertThat(transferSql.getValue()).contains("inv_transaction");
        assertThat(transferSql.getValue()).doesNotContain("lot_transaction");
        assertThat(transferSql.getValue()).contains("t.site_id IS DISTINCT FROM t.to_site_id",
                "t.warehouse_id IS DISTINCT FROM t.to_warehouse_id", "t.company_id=:cid", "t.inv_header_id=:id");
    }
}
