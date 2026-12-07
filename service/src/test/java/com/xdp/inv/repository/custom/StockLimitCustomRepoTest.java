package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;

import java.sql.ResultSet;

import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class StockLimitCustomRepoTest {
    private final MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);

    @Test
    void documentUsesMdItemsAndStorageWhenInventoryCatalogCopiesAreAbsent() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        StockLimitCustomRepo repo = new StockLimitCustomRepo(jdbc, catalog);
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_test");
        RequestContext context = RequestContext.of(137L, "tester");
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("id")).thenReturn(5L);
        when(rs.getObject("item_id", Long.class)).thenReturn(12L);
        when(rs.getObject("site_id", Long.class)).thenReturn(20L);
        when(rs.getObject("warehouse_id", Long.class)).thenReturn(30L);
        when(rs.getObject("to_site_id", Long.class)).thenReturn(21L);
        when(rs.getObject("to_warehouse_id", Long.class)).thenReturn(31L);
        when(rs.getString("unit")).thenReturn("BOX");
        when(rs.getBigDecimal("quantity")).thenReturn(BigDecimal.TEN);
        when(jdbc.query(anyString(), anyMap(), any(RowMapper.class))).thenAnswer(call -> {
            RowMapper<BaseTransactionDTO> mapper = call.getArgument(2);
            return List.of(mapper.mapRow(rs, 0));
        });
        when(catalog.itemsByIds(context, Set.of(12L)))
                .thenReturn(Map.of(12L, ItemDTO.builder().id(12L).code("MD-ONLY").unit("EA").build()));
        when(catalog.sitesByIds(context, Set.of(20L, 21L))).thenReturn(Map.of(
                20L, SiteDTO.builder().code("S1").build(), 21L, SiteDTO.builder().code("S2").build()));
        when(catalog.warehousesByIds(context, Set.of(30L, 31L))).thenReturn(Map.of(
                30L, WarehouseDTO.builder().code("W1").build(),
                31L, WarehouseDTO.builder().code("W2").build()));

        BaseTransactionDTO line = repo.documentLines(context, 100L, true).getFirst();
        assertThat(line.getItemCode()).isEqualTo("MD-ONLY");
        assertThat(line.getSiteCode()).isEqualTo("S1");
        assertThat(line.getWarehouseCode()).isEqualTo("W1");
        assertThat(line.getUnit()).isEqualTo("BOX");
        assertThat(line.getQuantity()).isEqualByComparingTo("10");
        assertThat(((InvTransactionDTO) line).getToWarehouseCode()).isEqualTo("W2");
        verify(catalog).itemsByIds(context, Set.of(12L));
        verify(catalog).sitesByIds(context, Set.of(20L, 21L));
        verify(catalog).warehousesByIds(context, Set.of(30L, 31L));
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), anyMap(), any(RowMapper.class));
        assertThat(sql.getValue()).doesNotContain("JOIN", ".item ", ".site ", ".warehouse ");
    }

    @Test
    void stockMapsMdItemIdAndPreservesAllBalanceQuantities() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        StockLimitCustomRepo repo = new StockLimitCustomRepo(jdbc, catalog);
        RequestContext context = RequestContext.of(137L, "tester");
        when(catalog.itemsByCodes(context, Set.of("MD-ONLY")))
                .thenReturn(Map.of("MD-ONLY", ItemDTO.builder().id(12L).code("MD-ONLY").build()));
        ResultSet rs = mock(ResultSet.class);
        when(rs.getLong("item_id")).thenReturn(12L);
        when(rs.getString("unit")).thenReturn("BOX");
        when(rs.getBigDecimal("quantity")).thenReturn(BigDecimal.TEN);
        when(rs.getBigDecimal("allocated")).thenReturn(BigDecimal.ONE);
        when(rs.getBigDecimal("own_quantity")).thenReturn(BigDecimal.ONE);
        when(jdbc.query(anyString(), anyMap(), any(RowMapper.class))).thenAnswer(call -> {
            RowMapper<BaseTransactionDTO> mapper = call.getArgument(2);
            return List.of(mapper.mapRow(rs, 0));
        });
        StockLimitCustomRepo.Balance balance = (StockLimitCustomRepo.Balance)
                repo.stock(context, Set.of("MD-ONLY"), Set.of(), Set.of(), 5L).getFirst();
        assertThat(balance.getItemCode()).isEqualTo("MD-ONLY");
        assertThat(balance.getUnit()).isEqualTo("BOX");
        assertThat(balance.getQuantity()).isEqualByComparingTo("10");
        assertThat(balance.getAllocated()).isEqualByComparingTo("1");
        assertThat(balance.getOwnQuantity()).isEqualByComparingTo("1");
    }

    @Test
    void missingMdItemCannotSilentlyBecomeZeroStock() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        StockLimitCustomRepo repo = new StockLimitCustomRepo(jdbc, catalog);
        RequestContext context = RequestContext.of(137L, "tester");
        try (MockedStatic<MessageContext> messages = mockStatic(MessageContext.class)) {
            messages.when(() -> MessageContext.getMessage(eq("stock_limit.item_unavailable"), any(Object[].class)))
                    .thenReturn("Missing item MD-ONLY");
            assertThatThrownBy(() -> repo.stock(context, Set.of("MD-ONLY"), Set.of(), Set.of()))
                    .isInstanceOf(BusinessException.class).hasMessageContaining("MD-ONLY");
        }
        verifyNoInteractions(jdbc);
    }

    @Test
    void stockReturnsEmptyOnlyWhenItemCodesEmpty() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        StockLimitCustomRepo repo = new StockLimitCustomRepo(jdbc, catalog);
        RequestContext context = RequestContext.of(137L, "tester");

        assertThat(repo.stock(context, Set.of(), Set.of("S1"), Set.of("W1"))).isEmpty();
        assertThat(repo.stock(context, null, Set.of("S1"), Set.of("W1"))).isEmpty();

        verifyNoInteractions(jdbc);
    }

    @Test
    void stockExecutesQueryWithParams() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        StockLimitCustomRepo repo = new StockLimitCustomRepo(jdbc, catalog);
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_test");
        RequestContext context = RequestContext.of(137L, "tester");

        when(catalog.itemsByCodes(context, Set.of("ITEM01"))).thenReturn(
                Map.of("ITEM01", ItemDTO.builder().id(9L).code("ITEM01").build()));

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
        assertThat(sqlCaptor.getValue()).doesNotContain(":sites", ":warehouses", "location_id",
                "JOIN scm_inv_test.site", "JOIN scm_inv_test.warehouse", "JOIN scm_inv_test.item");
        assertThat(paramsCaptor.getValue()).containsEntry("cid", 137L);
        assertThat(paramsCaptor.getValue().get("itemIds")).isEqualTo(Set.of(9L));
        assertThat(paramsCaptor.getValue()).doesNotContainKeys("warehouses", "sites");
    }

    @Test
    void documentLinesReturnsEmptyWhenHeaderIdNull() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        StockLimitCustomRepo repo = new StockLimitCustomRepo(jdbc, catalog);
        RequestContext context = RequestContext.of(137L, "tester");

        assertThat(repo.documentLines(context, null, false)).isEmpty();
        verifyNoInteractions(jdbc);
    }

    @Test
    void documentLinesDifferentiatesTransferAndRegularTransactions() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        StockLimitCustomRepo repo = new StockLimitCustomRepo(jdbc, catalog);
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
