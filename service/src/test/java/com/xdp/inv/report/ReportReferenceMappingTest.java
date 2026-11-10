package com.xdp.inv.report;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportHeader;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportResponse;
import com.xdp.inv.report.goods_issue.service.GoodsIssueReportService;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportHeader;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportResponse;
import com.xdp.inv.report.goods_receipt.service.GoodsReceiptReportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportRequest;
import com.xdp.inv.report.goods_issue.repository.GoodsIssueReportRepository;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportRequest;
import com.xdp.inv.report.goods_receipt.repository.GoodsReceiptReportRepository;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.withSettings;
import static org.mockito.Answers.RETURNS_DEFAULTS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Checks JDBC mapping, regrouping by header and the additive JSON response contract. */
class ReportReferenceMappingTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void receiptPreservesMultipleAuditReferencesProductionSnapshotsAndNullLegacyFields() throws Exception {
        var jdbc = jdbc("GR", "source_transaction");
        var repo = new GoodsReceiptReportRepository(jdbc, json);
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_service_h2");
        var headers = repo.searchHeaders(100L, new GoodsReceiptReportRequest(), 0, 10, "{}").rows();
        assertThat(headers).hasSize(3);
        assertThat(headers.getFirst().adjustmentType()).isEqualTo("AUDIT");
        var audits = headers.getFirst().details();
        assertThat(audits).extracting(d -> d.refHeaderCode()).containsExactly("AUD-A", "AUD-B");
        assertThat(audits).extracting(d -> d.refId()).containsExactly(101L, 102L);
        assertThat(audits).allSatisfy(d -> {
            assertThat(d.refType()).isEqualTo("AUDIT");
            assertThat(d.refCode()).isNull();
            assertThat(d.prdOrdId()).isNull();
        });
        var production = json.valueToTree(headers.get(1)).path("details").get(0);
        assertThat(production.path("prdOrdId").asLong()).isEqualTo(501L);
        assertThat(production.path("prdOrdCode").asText()).isEqualTo("PRD-SNAPSHOT");
        assertThat(production.path("refHeaderCode").asText()).isEqualTo("REQ-1");
        assertThat(production.path("refId").asLong()).isEqualTo(201L);
        assertThat(headers.get(2).details().getFirst().prdOrdId()).isNull();
        assertThat(headers.get(2).details().getFirst().refId()).isNull();
    }

    @Test
    void issuePreservesMultipleAuditReferencesProductionSnapshotsAndNullLegacyFields() throws Exception {
        var jdbc = jdbc("GI", "it");
        var repo = new GoodsIssueReportRepository(jdbc, json);
        ReflectionTestUtils.setField(repo, "dbSchema", "scm_inv_service_h2");
        var headers = repo.searchHeaders(100L, new GoodsIssueReportRequest(), 0, 10, "{}").rows();
        assertThat(headers).hasSize(3);
        assertThat(headers.getFirst().adjustmentType()).isEqualTo("AUDIT");
        var audits = headers.getFirst().transactions();
        assertThat(audits).extracting(d -> d.refHeaderCode()).containsExactly("AUD-A", "AUD-B");
        assertThat(audits).extracting(d -> d.refId()).containsExactly(101L, 102L);
        assertThat(audits).allSatisfy(d -> {
            assertThat(d.refType()).isEqualTo("AUDIT");
            assertThat(d.refCode()).isNull();
            assertThat(d.prdOrdId()).isNull();
        });
        var production = json.valueToTree(headers.get(1)).path("transactions").get(0);
        assertThat(production.path("prdOrdId").asLong()).isEqualTo(501L);
        assertThat(production.path("prdOrdCode").asText()).isEqualTo("PRD-SNAPSHOT");
        assertThat(production.path("refHeaderCode").asText()).isEqualTo("REQ-1");
        assertThat(production.path("refId").asLong()).isEqualTo(201L);
        assertThat(headers.get(2).transactions().getFirst().prdOrdId()).isNull();
        assertThat(headers.get(2).transactions().getFirst().refId()).isNull();
    }

    @SuppressWarnings("unchecked")
    private NamedParameterJdbcTemplate jdbc(String transaction, String source) throws Exception {
        var jdbc = mock(NamedParameterJdbcTemplate.class);
        List<ResultSet> fixtures = List.of(
                row(1, 11, "AUDIT", "AUD-A", 101L, null, transaction),
                row(1, 12, "AUDIT", "AUD-B", 102L, null, transaction),
                row(2, 21, null, "REQ-1", 201L, 501L, transaction),
                row(3, 31, "AUDIT", "OLD-AUD", null, null, transaction));
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class)))
                .thenAnswer(invocation -> {
                    String sql = invocation.getArgument(0);
                    assertThat(sql).contains(source + ".prd_ord_id", source + ".prd_ord_code",
                            source + ".ref_header_code", source + ".ref_id", "line_ref_type", "line_ref_code")
                            .doesNotContain("production_order_id", "production_order_code");
                    MapSqlParameterSource parameters = invocation.getArgument(1);
                    assertThat(parameters.getValue("companyId")).isEqualTo(100L);
                    NamedParameterUtils.buildValueArray(NamedParameterUtils.parseSqlStatement(sql), parameters, null);
                    String runnable = sql.substring(sql.indexOf("*/") + 2);
                    assertThat(runnable).doesNotContain("scm_inv_service_h2.item ", "scm_inv_service_h2.site ",
                            "scm_inv_service_h2.category ", "scm_inv_service_h2.warehouse ", "scm_inv_service_h2.warehouse_location ",
                            "item_code", "item_name", "goods_type_code", "site_code", "warehouse_code", "location_code");
                    RowMapper<Object> mapper = invocation.getArgument(2);
                    var result = new ArrayList<Object>();
                    for (int i = 0; i < fixtures.size(); i++) result.add(mapper.mapRow(fixtures.get(i), i));
                    return result;
                });
        return jdbc;
    }

    private ResultSet row(long header, long transactionId, String adjustment, String ref,
                          Long refId, Long productionId, String transaction) throws Exception {
        Set<String> removed = Set.of("item_code", "item_name", "goods_type_id", "goods_type_code", "goods_type_name",
                "goods_group_id", "goods_group_code", "goods_group_name", "site_code", "site_name", "warehouse_code",
                "warehouse_name", "location_code", "location_name", "transfer_warehouse_code", "transfer_warehouse_name");
        ResultSet rs = mock(ResultSet.class, withSettings().defaultAnswer(call -> {
            if (call.getArguments().length > 0 && call.getArgument(0) instanceof String column && removed.contains(column)) {
                throw new AssertionError("Row mapper still reads removed MD column " + column);
            }
            return RETURNS_DEFAULTS.answer(call);
        }));
        var longs = new java.util.HashMap<String, Long>(Map.of("header_id", header,
                "movement_id", transactionId, "inv_transaction_id", transactionId, "total_elements", 3L));
        longs.put("ref_id", refId);
        longs.put("prd_ord_id", productionId);
        var wasNull = new AtomicBoolean();
        when(rs.getLong(anyString())).thenAnswer(invocation -> {
            Long value = longs.get(invocation.getArgument(0));
            wasNull.set(value == null);
            return value == null ? 0L : value;
        });
        when(rs.wasNull()).thenAnswer(invocation -> wasNull.get());
        when(rs.getString("transaction")).thenReturn(adjustment == null ? transaction :
                "GR".equals(transaction) ? "ADJ-IN" : "ADJ-OUT");
        when(rs.getString("adjustment_type")).thenReturn(adjustment);
        when(rs.getString("accounting_status")).thenReturn("MISSING");
        when(rs.getString("line_ref_type")).thenReturn(adjustment == null ? "WMS" : "AUDIT");
        when(rs.getString("ref_header_code")).thenReturn(ref);
        when(rs.getString("prd_ord_code")).thenReturn(productionId == null ? null : "PRD-SNAPSHOT");
        return rs;
    }

    @Test
    void issueMapsCompleteHeaderAndLotsAfterPagingWithoutLoadingUnpagedCatalog() throws Exception {
        GoodsIssueReportRepository repository = mock(GoodsIssueReportRepository.class);
        GoodsIssueReportHeader header = json.readValue("""
                {"headerId":1,"transaction":"GI","transactionCount":2,"mixedUnits":true,"totalQuantity":null,"totalAmount":125.123456789012345,
                 "transactions":[
                   {"invTransactionId":12,"itemId":2,"siteId":10,"warehouseId":20,"locationId":30,"unit":"EA","pricingMethod":"FIFO",
                    "amount":0,"inventoryAmount":0,"costVarianceAmount":0,"refHeaderCode":"AUD-1","refId":90,"debitAccounts":[],"creditAccounts":[],"lots":[]},
                   {"invTransactionId":11,"itemId":1,"siteId":10,"warehouseId":20,"locationId":30,"unit":"KG","pricingMethod":"STANDARD_COST",
                    "amount":125.123456789012345,"inventoryAmount":120.123456789012345,"costVarianceAmount":5,"debitAccounts":[],"creditAccounts":[],
                    "lots":[{"lotTransactionId":100,"lotId":101,"lotCode":"LOT-1","siteId":10,"warehouseId":21,"locationId":31,
                             "quantity":2,"unitCost":0,"originalUnitCost":60.0617283945061725,"amount":0,"inventoryAmount":120.123456789012345,"costVarianceAmount":-120.123456789012345}]}]}
                """, GoodsIssueReportHeader.class);
        when(repository.searchHeaders(eq(100L), any(), eq(2), eq(5), eq("{}")))
                .thenReturn(new GoodsIssueReportRepository.HeaderDataset(List.of(header), 51));
        MdInventoryCatalog catalog = reportCatalog();
        GoodsIssueReportService service = new GoodsIssueReportService(repository, catalog, json);

        GoodsIssueReportResponse response = service.search(RequestContext.of(100L, "tester"), new GoodsIssueReportRequest(), 2, 5);

        assertThat(response.totalElements()).isEqualTo(51);
        assertThat(response.content()).singleElement().satisfies(result -> {
            assertThat(result.transactions()).extracting(row -> row.itemCode()).containsExactly("A-MD", "B-MD");
            assertThat(result.totalAmount()).isEqualByComparingTo("125.123456789012345");
            assertThat(result.totalQuantity()).isNull();
            assertThat(result.mixedUnits()).isTrue();
            assertThat(result.transactions().getFirst().pricingMethod()).isEqualTo("STANDARD_COST");
            assertThat(result.transactions().getFirst().amount()).isSameAs(header.transactions().get(1).amount());
            assertThat(result.transactions().getFirst().lots()).singleElement().satisfies(lot -> {
                assertThat(lot.warehouseCode()).isEqualTo("WH-SOURCE");
                assertThat(lot.locationCode()).isEqualTo("LOC-SOURCE");
                assertThat(lot.unitCost()).isZero();
                assertThat(lot.inventoryAmount()).isEqualByComparingTo("120.123456789012345");
            });
            assertThat(result.transactions().get(1).refHeaderCode()).isEqualTo("AUD-1");
            assertThat(result.transactions().get(1).refId()).isEqualTo(90L);
        });
        verify(repository, never()).findDimensions(any(), any());
        verify(catalog).references(any(), any());
        verify(catalog).categoriesByIds(any(), eq(Set.of(40L, 41L)));
        verifyNoMoreInteractions(catalog);
    }

    @Test
    void receiptUsesMdFiltersBeforeHeaderCountAndKeepsUnmatchedDetailsAndTransferSource() throws Exception {
        GoodsReceiptReportRepository repository = mock(GoodsReceiptReportRepository.class);
        when(repository.findDimensions(eq(100L), any())).thenReturn(List.<Object[]>of(new Object[]{1L,10L,20L,30L}));
        GoodsReceiptReportHeader header = json.readValue("""
                {"headerId":1,"transaction":"TRANSFER","detailCount":2,"totalQuantity":5,"totalAmount":125.123456789012345,
                 "details":[
                   {"movementId":12,"itemId":2,"siteId":10,"warehouseId":20,"locationId":30,"unit":"EA","quantity":3,"amount":0,"unitCost":0,
                    "transferWarehouseId":21,"refHeaderCode":"AUD-2","refId":91,"materialAccounts":[],"counterpartAccounts":[]},
                   {"movementId":11,"itemId":1,"siteId":10,"warehouseId":20,"locationId":30,"unit":"EA","quantity":2,"amount":125.123456789012345,
                    "materialAccounts":[],"counterpartAccounts":[]}]}
                """, GoodsReceiptReportHeader.class);
        MdInventoryCatalog catalog = reportCatalog();
        when(catalog.itemConfigurations(any())).thenCallRealMethod();
        when(repository.searchHeaders(eq(100L), any(), eq(0), eq(5), anyString())).thenAnswer(call -> {
            assertThat(json.readTree((String) call.getArgument(4)).path("items").findValuesAsText("code"))
                    .containsExactlyInAnyOrder("A-MD", "B-MD");
            return new GoodsReceiptReportRepository.HeaderDataset(List.of(header), 51);
        });
        GoodsReceiptReportRequest request = new GoodsReceiptReportRequest();
        request.setItemCodes(List.of("A-MD"));
        request.setKeyword("Nhà máy MD");
        GoodsReceiptReportService service = new GoodsReceiptReportService(repository, catalog, json);

        GoodsReceiptReportResponse response = service.search(RequestContext.of(100L, "tester"), request, 0, 5);

        assertThat(response.totalElements()).isEqualTo(51);
        assertThat(response.content()).singleElement().satisfies(result -> {
            assertThat(result.details()).extracting(row -> row.itemCode()).containsExactly("A-MD", "B-MD");
            assertThat(result.totalAmount()).isEqualByComparingTo("125.123456789012345");
            assertThat(result.details().get(1).transferWarehouseCode()).isEqualTo("WH-SOURCE");
            assertThat(result.details().get(1).refHeaderCode()).isEqualTo("AUD-2");
            assertThat(result.details().get(1).unitCost()).isZero();
        });
        verify(repository).findDimensions(eq(100L), eq(request));
        verify(catalog).references(any(), any());
        verify(catalog).categoriesByIds(any(), eq(Set.of(40L, 41L)));
        verify(catalog).itemConfigurations(any());
        verifyNoMoreInteractions(catalog);
    }

    private MdInventoryCatalog reportCatalog() {
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        when(catalog.references(any(), any())).thenReturn(new MdInventoryCatalog.CatalogReferences(
                Map.of(1L, ItemDTO.builder().id(1L).code("A-MD").goodsTypeId(40L).goodsGroupId(41L).build(),
                        2L, ItemDTO.builder().id(2L).code("B-MD").build()),
                Map.of(10L, SiteDTO.builder().id(10L).code("S-MD").name("Nhà máy MD").build()),
                Map.of(20L, WarehouseDTO.builder().id(20L).code("WH-MD").build(),
                        21L, WarehouseDTO.builder().id(21L).code("WH-SOURCE").build()),
                Map.of(30L, WarehouseLocationDTO.builder().id(30L).code("LOC-MD").build(),
                        31L, WarehouseLocationDTO.builder().id(31L).code("LOC-SOURCE").build())));
        when(catalog.categoriesByIds(any(), any())).thenReturn(Map.of(
                40L, CategoryDetailsDTO.builder().id(40L).type("goods-type").code("TYPE-MD").build(),
                41L, CategoryDetailsDTO.builder().id(41L).type("goods-group").code("GROUP-MD").build()));
        return catalog;
    }
}
