package com.xdp.inv.repository;

import com.xdp.inv.repository.custom.ItemCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.condition.ConditionSqlBuilder;
import com.xdp.scm_inv.sdk.dto.search.ItemSearch;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Kiểm tra SQL thực tế của cả trang dữ liệu và tổng số khi lọc tài khoản. */
class ItemCustomRepoAccountFilterTest {

    @Test
    void syncReplacesOnlyProvidedConfigurationAndAppendsHistoryWithoutDeletingIt() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        ItemCustomRepo repo = syncRepository(jdbc);
        repo.applyCatalogSnapshot(137L, 101L, """
                {"item":[{"id":101,"company_id":137}],"item_packaging":[],
                 "item_exchange_history":[{"id":301,"company_id":137,"item_id":101,"rate":1.123456789012}]}
                """, false);

        verify(jdbc).update(eq("DELETE FROM inv_sync.item_packaging WHERE company_id=:company AND item_id=:item AND id NOT IN (:ids)"),
                argThat((Map<String, ?> params) -> params.get("company").equals(137L) && params.get("item").equals(101L)));
        verify(jdbc).update(startsWith("INSERT INTO inv_sync.item_exchange_history "), anyMap());
        verify(jdbc, never()).update(startsWith("DELETE FROM inv_sync.item_exchange_history"), anyMap());
        verify(jdbc, never()).update(startsWith("UPDATE inv_sync.item_exchange_history"), anyMap());
        verify(jdbc, never()).update(contains("inv_sync.item_attribute"), anyMap());
        verify(jdbc, never()).update(startsWith("UPDATE inv_sync.item "), anyMap());
    }

    @Test
    void syncRejectsConflictingImmutableHistoryWithoutUpdatingOrInsertingIt() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        ItemCustomRepo repo = syncRepository(jdbc);
        when(jdbc.queryForObject(startsWith("SELECT count(*) FROM inv_sync.item_exchange_history"), anyMap(), eq(Long.class)))
                .thenReturn(1L);
        assertThatThrownBy(() -> repo.applyCatalogSnapshot(137L, 101L, """
                {"item":[{"id":101,"company_id":137}],
                 "item_exchange_history":[{"id":301,"company_id":137,"item_id":101,"rate":2}]}
                """, false)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("immutable Item history");
        verify(jdbc, never()).update(anyString(), anyMap());
    }

    private ItemCustomRepo syncRepository(NamedParameterJdbcTemplate jdbc) {
        ItemCustomRepo repo = new ItemCustomRepo(jdbc, mock(ConditionSqlBuilder.class));
        ReflectionTestUtils.setField(repo, "dbSchema", "inv_sync");
        doReturn(Map.of("item_packaging", List.of("id", "company_id", "item_id"),
                "item_exchange_history", List.of("id", "company_id", "item_id", "rate")))
                .when(jdbc).query(contains("information_schema.columns"), anyMap(),
                        ArgumentMatchers.<ResultSetExtractor<Map<String, List<String>>>>any());
        when(jdbc.queryForObject(anyString(), anyMap(), eq(Long.class))).thenReturn(0L);
        return repo;
    }

    @Test
    void kafkaSnapshotPreservesNumericPrecisionAndDistinguishesMissingFromExplicitEmptyDetails() {
        ItemCustomRepo repo = new ItemCustomRepo(mock(NamedParameterJdbcTemplate.class), mock(ConditionSqlBuilder.class));
        String snapshot = "{\"item\":[{\"id\":101,\"company_id\":137}],"
                + "\"item_exchange\":[{\"id\":202,\"rate\":12345678901234567890.123456789012}],\"item_packaging\":[]}";
        assertThat(repo.readCatalogSnapshot(snapshot).get("item_exchange").getFirst().get("rate"))
                .isEqualTo(new BigDecimal("12345678901234567890.123456789012"));
        assertThat(repo.readCatalogSnapshot(snapshot)).containsKey("item_packaging").doesNotContainKey("item_attribute");
        assertThat(repo.readCatalogSnapshot(snapshot).get("item_packaging")).isEmpty();
    }

    @Test
    void kafkaCannotSelectStockTablesOrAnotherCompanyForAnItemSnapshot() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        ItemCustomRepo repo = new ItemCustomRepo(jdbc, mock(ConditionSqlBuilder.class));
        assertThatThrownBy(() -> repo.readCatalogSnapshot("{\"item\":[{\"id\":101}],\"item_warehouse\":[]}"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> repo.applyCatalogSnapshot(137L, 101L,
                "{\"item\":[{\"id\":101,\"company_id\":999}]}", true)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> repo.applyCatalogSnapshot(137L, 101L,
                "{\"item\":[{\"id\":101.5,\"company_id\":137}]}", true)).isInstanceOf(ArithmeticException.class);
        verifyNoInteractions(jdbc);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void searchAndCountUseJoinedCategoryAliasAndBoundTenant(boolean filtered) {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        ItemCustomRepo repo = new ItemCustomRepo(jdbc, mock(ConditionSqlBuilder.class));
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_service");
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class),
                ArgumentMatchers.<RowMapper<ItemDTO>>any()))
                .thenReturn(List.<ItemDTO>of());
        when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class), eq(Long.class)))
                .thenReturn(0L);
        ItemSearch search = ItemSearch.builder().accountIds(Set.of(filtered ? "156" : "#")).build();

        repo.search(RequestContext.of(1L, "tester"), search, PageRequest.of(0, 20));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> params = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc).query(sql.capture(), params.capture(),
                ArgumentMatchers.<RowMapper<ItemDTO>>any());
        verify(jdbc).queryForObject(sql.capture(), params.capture(), eq(Long.class));
        verifyNoMoreInteractions(jdbc);
        for (String query : sql.getAllValues()) {
            assertThat(query).contains("category cgg", "it.company_id = :cid").doesNotContain("cg.");
            if (filtered) {
                assertThat(query).contains("cgg.account_id IN (:accountIds)",
                        "cgg.revenue_account IN (:accountIds)", "cgg.cogs_account IN (:accountIds)");
            } else {
                assertThat(query).doesNotContain(":accountIds");
            }
        }
        for (MapSqlParameterSource values : params.getAllValues()) {
            assertThat(values.getValue("cid")).isEqualTo(1L);
            assertThat(values.hasValue("accountIds")).isEqualTo(filtered);
            if (filtered) {
                assertThat(values.getValue("accountIds")).isEqualTo(Set.of("156"));
            }
        }
    }
}
