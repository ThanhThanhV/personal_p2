package com.xdp.inv.report.item_history;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportResponse;
import com.xdp.inv.report.item_history.service.ItemHistoryReportServiceV2;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.shared.CategorySharedService;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.SiteSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRequest;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportSort;
import com.xdp.inv.report.item_history.repository.ItemHistoryReportCustomRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.math.BigDecimal;
import java.sql.ResultSet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.withSettings;
import static org.mockito.Answers.RETURNS_DEFAULTS;

class ItemHistoryReportCustomRepositoryTest {
    @SuppressWarnings("unchecked")
    @Test
    void searchUsesExactlyOneDatabaseStatement() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenReturn(List.of());
        ItemHistoryReportCustomRepository repository = new ItemHistoryReportCustomRepository(jdbc);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

        var result = repository.search(8399534749773824L, new ItemHistoryReportRequest(),
                0, 50, ItemHistoryReportSort.TRANSACTION_DATE, "DESC", "{}");

        assertThat(result.rows()).isEmpty();
        assertThat(result.totalElements()).isZero();
        verify(jdbc, times(1)).query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class));
    }

    @SuppressWarnings("unchecked")
    @Test
    void transferV2ProducesSourceAndTargetHistoryRows() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenReturn(List.of());
        ItemHistoryReportCustomRepository repository = new ItemHistoryReportCustomRepository(jdbc);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

        repository.search(100L, new ItemHistoryReportRequest(), 0, 50,
                ItemHistoryReportSort.TRANSACTION_DATE, "DESC", "{}");

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbc).query(sql.capture(), any(MapSqlParameterSource.class), any(RowMapper.class));
        assertThat(sql.getValue())
                .contains("ih.transaction = 'TRANSFER'")
                .contains("UPPER(lt.ref_type) = 'SOURCE'")
                .contains("lt.status <> 0");
    }

    @Test
    @SuppressWarnings({"rawtypes", "unchecked"})
    void mapsMdAndPageExchangesInBatchesAndNeverReadsRemovedColumns() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        Set<String> forbidden = Set.of("item_code", "item_name", "site_code", "site_name", "warehouse_code", "warehouse_name", "base_unit", "unit_exchanges");
        ResultSet data = mock(ResultSet.class, withSettings().defaultAnswer(call -> {
            if (call.getArguments().length > 0 && call.getArgument(0) instanceof String column && forbidden.contains(column)) {
                throw new AssertionError("Mapper still reads MD column " + column);
            }
            return RETURNS_DEFAULTS.answer(call);
        }));
        when(data.getLong(anyString())).thenAnswer(call -> Map.of("item_id", 1L, "site_id", 10L,
                "warehouse_id", 20L, "total_elements", 37L, "ref_id", 99L).getOrDefault(call.getArgument(0), 0L));
        when(data.getBigDecimal("amount")).thenReturn(new BigDecimal("123.123456789012345"));
        when(data.getBigDecimal("quantity")).thenReturn(BigDecimal.ZERO);
        when(data.getString("exchange_unit")).thenReturn("BOX-SNAPSHOT");
        when(data.getString("ref_header_code")).thenReturn("AUD-MD");
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(call -> {
                    String sql = call.getArgument(0);
                    MapSqlParameterSource parameters = call.getArgument(1);
                    NamedParameterUtils.buildValueArray(NamedParameterUtils.parseSqlStatement(sql), parameters, null);
                    if (sql.contains("SELECT DISTINCT item_id, site_id, warehouse_id FROM (")) {
                        assertThat(sql).contains("h.status = 1", "t.trans_date", "lot.inv_header_id", ":fromDate", ":toDate");
                        return List.<Object[]>of(new Object[]{1L, 10L, 20L, null}, new Object[]{1L, 10L, 20L, null});
                    }
                    String runnable = sql.substring(sql.indexOf("*/") + 2).replace("\r\n", "\n");
                    assertThat(runnable).doesNotContain("scm_inv_service.item ", "scm_inv_service.item_exchange ",
                            "scm_inv_service.site ", "scm_inv_service.warehouse ")
                            .contains("jsonb_to_recordset", "PARTITION BY it.id", "it.total_amount IS NULL", "UNION ALL", "LIMIT :limit OFFSET :offset");
                    String projection = runnable.substring(runnable.lastIndexOf("\nSELECT\n"), runnable.lastIndexOf("FROM filtered"));
                    assertThat(projection).doesNotContain("item_code", "item_name", "site_name", "warehouse_name", "base_unit", "unit_exchanges");
                    assertThat(parameters.getValue("keyword")).isEqualTo("%md hàng%");
                    assertThat(parameters.getValue("offset")).isEqualTo(10L);
                    RowMapper mapper = call.getArgument(2);
                    return List.of(mapper.mapRow(data, 0), mapper.mapRow(data, 1));
                });
        ItemHistoryReportCustomRepository repository = new ItemHistoryReportCustomRepository(jdbc);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");
        ItemSharedService items = mock(ItemSharedService.class);
        SiteSharedService sites = mock(SiteSharedService.class);
        WarehouseSharedService warehouses = mock(WarehouseSharedService.class);
        when(items.findMapByIds(100L, "tester", Set.of(1L))).thenReturn(Map.of(1L,
                ItemDTO.builder().id(1L).code("MD-I").name("MD hàng").unit("EA-MD").pricingMethod("FIFO").build()));
        when(items.findExchangeMapByItemIds(100L, "tester", Set.of(1L))).thenReturn(Map.of(1L, List.of(
                ItemExchangeDTO.builder().id(2L).itemId(1L).fromUnit("BOX").toUnit("EA").rate(new BigDecimal("12.123456789012"))
                        .status(1).lock(true).build(),
                ItemExchangeDTO.builder().id(3L).itemId(1L).fromUnit("BOX").toUnit("EA").rate(BigDecimal.TEN).status(0).build())));
        when(sites.findMapByIds(100L, "tester", Set.of(10L)))
                .thenReturn(Map.of(10L, SiteDTO.builder().id(10L).code("MD-S").name("Nhà máy MD").build()));
        when(warehouses.findMapByIds(100L, "tester", Set.of(20L)))
                .thenReturn(Map.of(20L, WarehouseDTO.builder().id(20L).code("MD-W").name("Kho MD").build()));
        MdInventoryCatalog catalog = new MdInventoryCatalog(mock(CategorySharedService.class), items, sites, warehouses,
                mock(WarehouseLocationSharedService.class));
        ItemHistoryReportServiceV2 service = new ItemHistoryReportServiceV2(repository, catalog, new ObjectMapper());
        ItemHistoryReportRequest request = new ItemHistoryReportRequest();
        request.setKeyword("MD hàng");

        ItemHistoryReportResponse response = service.search(RequestContext.of(100L, "tester"), request, 1, 10,
                ItemHistoryReportSort.ITEM_CODE, "ASC");

        assertThat(response.totalElements()).isEqualTo(37);
        assertThat(response.content()).hasSize(2).allSatisfy(row -> {
            assertThat(row.itemCode()).isEqualTo("MD-I");
            assertThat(row.siteName()).isEqualTo("Nhà máy MD");
            assertThat(row.warehouseName()).isEqualTo("Kho MD");
            assertThat(row.amount()).isEqualByComparingTo("123.123456789012345");
            assertThat(row.unitCost()).isNull();
            assertThat(row.quantity()).isZero();
            assertThat(row.exchangeUnit()).isEqualTo("BOX-SNAPSHOT");
            assertThat(row.baseUnit()).isEqualTo("EA-MD");
            assertThat(row.refHeaderCode()).isEqualTo("AUD-MD");
            assertThat(row.refId()).isEqualTo(99L);
            assertThat(row.unitExchanges()).singleElement().satisfies(rule -> {
                assertThat(rule.rate()).isEqualByComparingTo("12.123456789012");
                assertThat(rule.locked()).isTrue();
            });
        });
        verify(items).findMapByIds(100L, "tester", Set.of(1L));
        verify(items).findExchangeMapByItemIds(100L, "tester", Set.of(1L));
        verify(sites).findMapByIds(100L, "tester", Set.of(10L));
        verify(warehouses).findMapByIds(100L, "tester", Set.of(20L));
        verifyNoMoreInteractions(items, sites, warehouses);
    }

    @Test
    @SuppressWarnings("unchecked")
    void expandsGroupTransactionTypesAndBindsSqlParametersCleanly() {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenReturn(List.of());
        ItemHistoryReportCustomRepository repository = new ItemHistoryReportCustomRepository(jdbc);
        ReflectionTestUtils.setField(repository, "dbSchema", "scm_inv_service");

        record Case(List<String> input, List<String> expected) {}
        List<Case> cases = List.of(
                new Case(List.of("Điều chuyển kho"), List.of("Điều chuyển từ", "Điều chuyển đến")),
                new Case(List.of("Điều chuyển từ"), List.of("Điều chuyển từ")),
                new Case(List.of("Điều chỉnh kho", "Tách/Gộp lô"), List.of(
                        "Điều chỉnh tăng", "Điều chỉnh giảm",
                        "Tách lô giảm", "Lô tách mới", "Gộp lô giảm", "Gộp lô tăng")),
                new Case(List.of(), List.of("#"))
        );

        for (Case c : cases) {
            var req = new ItemHistoryReportRequest();
            req.setTransactionTypes(c.input());
            repository.search(100L, req, 0, 50, ItemHistoryReportSort.TRANSACTION_DATE, "DESC", "{}");
        }

        ArgumentCaptor<String> sqlCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<MapSqlParameterSource> paramsCaptor = ArgumentCaptor.forClass(MapSqlParameterSource.class);
        verify(jdbc, times(cases.size())).query(sqlCaptor.capture(), paramsCaptor.capture(), any(RowMapper.class));

        String activeSql = sqlCaptor.getValue();
        for (int i = 0; i < cases.size(); i++) {
            MapSqlParameterSource params = paramsCaptor.getAllValues().get(i);
            assertThat(params.getValue("transactionTypes")).isEqualTo(cases.get(i).expected());
            NamedParameterUtils.buildValueArray(NamedParameterUtils.parseSqlStatement(activeSql), params, null);
        }
    }
}
