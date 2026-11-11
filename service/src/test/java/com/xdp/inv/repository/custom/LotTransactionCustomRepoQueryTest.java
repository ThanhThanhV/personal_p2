package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.search.LotTransactionSearch;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Set;
import java.math.BigDecimal;
import java.sql.ResultSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.never;

class LotTransactionCustomRepoQueryTest {

    @Test
    void rawMapperKeepsPricingSnapshotAndDoesNotReadRemovedCatalogColumns() throws Exception {
        ResultSet rows = mock(ResultSet.class);
        when(rows.getString("pricing_method")).thenReturn("FIFO");
        when(rows.getString("unit_base")).thenReturn("BOX");
        when(rows.getBigDecimal("standard_cost")).thenReturn(new BigDecimal("1.123456789012"));
        when(rows.getBigDecimal("quantity")).thenReturn(new BigDecimal("3.123456789012"));
        when(rows.getObject("item_id")).thenReturn(10L);
        when(rows.getObject("site_id")).thenReturn(20L);
        when(rows.getObject("warehouse_id")).thenReturn(30L);

        LotTransactionDTO result = LotTransactionCustomRepo.fromResultSet(rows, "#");

        assertThat(result.getPricingMethod()).isEqualTo("FIFO");
        assertThat(result.getUnitBase()).isEqualTo("BOX");
        assertThat(result.getStandardCost()).isEqualByComparingTo("1.123456789012");
        assertThat(result.getQuantity()).isEqualByComparingTo("3.123456789012");
        assertThat(result.getItemId()).isEqualTo(10L);
        assertThat(result.getWarehouseId()).isEqualTo(30L);
        for (String column : List.of("item_code", "item_name", "site_code", "warehouse_code", "location_code")) {
            verify(rows, never()).getString(column);
        }
    }

    @SuppressWarnings("unchecked")
    @Test
    void transferPairReadIsTenantScopedActiveAndBoundToTheSameBusinessLine() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        LotTransactionCustomRepo repository = repository(jdbc);

        repository.getListBy(RequestContext.of(100L, "tester"), Set.of(10L),
                ApplicationConstants.LotAction.TRANSFER.name(), Set.of(-1L));

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(MapSqlParameterSource.class), any(RowMapper.class));
        assertTransferPairContract(sql.getValue());
        assertThat(sql.getValue())
                .contains("main.status <> 0")
                .doesNotContain("main.ref_code LIKE 'TRANSFER_%'");
    }

    @SuppressWarnings("unchecked")
    @Test
    void transferSearchAndCountUseTheSamePairIdentityContract() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenReturn(List.of());
        when(jdbc.queryForObject(anyString(), any(MapSqlParameterSource.class),
                any(Class.class))).thenReturn(0);
        LotTransactionCustomRepo repository = repository(jdbc);
        LotTransactionSearch search = new LotTransactionSearch();
        search.setInvHeaderId(10L);
        search.setRefType(ApplicationConstants.LotAction.TRANSFER.name());

        repository.searchByItemIds(RequestContext.of(100L, "tester"), search, Set.of(-1L), PageRequest.of(0, 20));

        ArgumentCaptor<String> dataSql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> countSql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(dataSql.capture(), any(MapSqlParameterSource.class), any(RowMapper.class));
        verify(jdbc).queryForObject(countSql.capture(), any(MapSqlParameterSource.class), any(Class.class));
        assertTransferPairContract(dataSql.getValue());
        assertTransferPairContract(countSql.getValue());
    }

    private LotTransactionCustomRepo repository(NamedParameterJdbcTemplate jdbc) {
        LotTransactionCustomRepo repository = new LotTransactionCustomRepo(jdbc);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        return repository;
    }

    private void assertTransferPairContract(String sql) {
        assertThat(sql)
                .contains("target.company_id = main.company_id")
                .contains("target.inv_header_id = main.inv_header_id")
                .contains("target.inv_transaction_id IS NOT DISTINCT FROM main.inv_transaction_id")
                .contains("target.status <> 0")
                .contains("ih.company_id = main.company_id")
                .contains("ih.transaction = 'TRANSFER'")
                .contains("lm.company_id = main.company_id")
                .doesNotContain("JOIN scm_inv_service.item ", "JOIN scm_inv_service.site ",
                        "JOIN scm_inv_service.warehouse ", "JOIN scm_inv_service.warehouse_location ");
    }
}
