package com.xdp.inv.repository;

import com.xdp.inv.repository.custom.ItemCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.condition.ConditionSqlBuilder;
import com.xdp.scm_inv.sdk.dto.search.ItemSearch;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Kiểm tra SQL thực tế của cả trang dữ liệu và tổng số khi lọc tài khoản. */
class ItemCustomRepoAccountFilterTest {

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
