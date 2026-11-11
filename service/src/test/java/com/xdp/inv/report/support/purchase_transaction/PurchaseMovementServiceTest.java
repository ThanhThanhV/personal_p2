package com.xdp.inv.report.support.purchase_transaction;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.report.support.purchase_transaction.dto.*;
import com.xdp.inv.report.support.purchase_transaction.repository.PurchaseMovementRepository;
import com.xdp.inv.report.support.purchase_transaction.service.PurchaseMovementService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterUtils;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class PurchaseMovementServiceTest {
    private final PurchaseMovementRepository repository = mock(PurchaseMovementRepository.class);
    private final MdInventoryCatalog mdCatalog = mock(MdInventoryCatalog.class);
    private final PurchaseMovementService service = new PurchaseMovementService(repository, mdCatalog);

    @BeforeEach
    void mdScope() {
        when(mdCatalog.references(any(), anyCollection())).thenReturn(
                new MdInventoryCatalog.CatalogReferences(Map.of(), Map.of(), Map.of(), Map.of()));
    }
    private final RequestContext context = RequestContext.of(137L, "test");

    @Test
    void filtersMdCodeAndNameBeforeLimitThenReusesItemMapForBothWarehousesWithoutChangingRawMoney() throws Exception {
        PurchaseMovementRequest filter = request();
        filter.setItemCodes(List.of("ITEM-01"));
        filter.setItemKeyword("NHỰa");
        when(repository.findItemIds(eq(137L), any())).thenReturn(List.of(11L, 12L));
        when(mdCatalog.itemsByIds(context, Set.of(11L, 12L))).thenReturn(Map.of(
                11L, ItemDTO.builder().id(11L).code("ITEM-01").name("Hạt nhựa MD").build(),
                12L, ItemDTO.builder().id(12L).code("OTHER").name("Hạt nhựa khác").build()));
        BigDecimal zeroAmount = new BigDecimal("0.000000");
        PurchaseTransactionMovement raw = new PurchaseTransactionMovement(100L, 101L, filter.getFromDate(), "TR-01",
                "REF", "TRANSFER", false, "GR-01", 99L, 2, "LOT-01", "SERIAL-01", "KG",
                new BigDecimal("1.123456789012"), null, zeroAmount, "VND", "GL-01", "SOURCE", 11L, 1L, 2L);
        when(repository.find(eq(137L), any(), eq(50_001), eq(Set.of(11L)))).thenReturn(List.of(raw));
        when(mdCatalog.references(eq(context), anyCollection())).thenReturn(new MdInventoryCatalog.CatalogReferences(
                Map.of(), Map.of(), Map.of(
                        1L, WarehouseDTO.builder().id(1L).code("MD-SOURCE").name("Kho nguồn MD").build(),
                        2L, WarehouseDTO.builder().id(2L).code("MD-TARGET").name("Kho đích MD").build()), Map.of()));

        List<PurchaseTransactionMovement> result = service.find(context, filter);

        assertThat(result).singleElement().satisfies(row -> {
            assertThat(row.itemCode()).isEqualTo("ITEM-01");
            assertThat(row.itemName()).isEqualTo("Hạt nhựa MD");
            assertThat(row.warehouseCode()).isEqualTo("MD-SOURCE");
            assertThat(row.relatedWarehouseCode()).isEqualTo("MD-TARGET");
            assertThat(row.quantity()).isEqualByComparingTo("1.123456789012");
            assertThat(row.transactionAmount()).isSameAs(zeroAmount);
            assertThat(row.unitCost()).isNull();
            assertThat(row.sourceCount()).isEqualTo(2);
            assertThat(row.sourceGrTransactionId()).isEqualTo(99L);
        });
        Map<String, Object> json = new ObjectMapper().findAndRegisterModules().convertValue(result.getFirst(), Map.class);
        assertThat(json).containsEntry("warehouseCode", "MD-SOURCE")
                .doesNotContainKeys("itemId", "warehouseId", "relatedWarehouseId");
        verify(mdCatalog).itemsByIds(context, Set.of(11L, 12L));
        verify(mdCatalog).references(eq(context), argThat(dimensions -> dimensions.size() == 2
                && dimensions.stream().allMatch(dimension -> dimension[0] == null)));
        verifyNoMoreInteractions(mdCatalog);
        assertThat(filter.getItemKeyword()).isEqualTo("NHỰa");
    }

    @Test
    void unmatchedMdFilterReturnsEmptyBeforeLineageQueryInsteadOfDroppingTheFilter() {
        PurchaseMovementRequest filter = request();
        filter.setItemKeyword("missing");
        when(repository.findItemIds(eq(137L), any())).thenReturn(List.of(11L));
        when(mdCatalog.itemsByIds(context, Set.of(11L)))
                .thenReturn(Map.of(11L, ItemDTO.builder().id(11L).code("ITEM").name("Name").build()));

        assertThat(service.find(context, filter)).isEmpty();

        verify(repository, never()).find(any(), any(), anyInt(), anySet());
    }

    @Test
    @SuppressWarnings("unchecked")
    void nativeMovementReadsIdsAndPreservesLineageAndRawTransactionAmount() throws Exception {
        NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
        PurchaseMovementRepository actualRepository = new PurchaseMovementRepository(jdbc);
        ReflectionTestUtils.setField(actualRepository, "schema", "scm_inv_service");
        ResultSet rows = mock(ResultSet.class);
        when(rows.getLong(anyString())).thenReturn(1L);
        when(rows.getTimestamp("document_date")).thenReturn(Timestamp.from(request().getFromDate()));
        when(rows.getObject(anyString(), eq(Long.class))).thenReturn(1L);
        when(rows.getString(anyString())).thenAnswer(call -> {
            String column = call.getArgument(0);
            assertThat(column).isNotIn("item_code", "item_name", "warehouse_code", "warehouse_name",
                    "related_warehouse_code", "related_warehouse_name");
            return column;
        });
        when(rows.getBigDecimal("transaction_amount")).thenReturn(new BigDecimal("0.000000"));
        when(rows.getBigDecimal("quantity")).thenReturn(new BigDecimal("1.123456789012"));
        when(jdbc.query(anyString(), any(MapSqlParameterSource.class), any(RowMapper.class))).thenAnswer(call -> {
            String full = call.getArgument(0);
            MapSqlParameterSource parameters = call.getArgument(1);
            NamedParameterUtils.buildValueArray(NamedParameterUtils.parseSqlStatement(full), parameters, null);
            String sql = full.replaceAll("(?s)/\\*.*?\\*/", "");
            assertThat(sql).contains("WITH RECURSIVE headers", "t.item_id = ANY(CAST(:itemIds AS bigint[]))",
                            "l.item_id = ANY(CAST(:itemIds AS bigint[]))", "UNION", "LEAST(a.cutoff, edge.event_time)",
                            "source.ref_code", "target.ref_code", "LIMIT :limit")
                    .doesNotContain("scm_inv_service.item ", "scm_inv_service.warehouse ", "i.code", "i.name");
            assertThat(parameters.getValue("allItems")).isEqualTo(false);
            RowMapper<PurchaseTransactionMovement> mapper = call.getArgument(2);
            return List.of(mapper.mapRow(rows, 0));
        });

        List<PurchaseTransactionMovement> result = actualRepository.find(137L, request(), 50_001, Set.of(11L));

        assertThat(result.getFirst().quantity()).isEqualByComparingTo("1.123456789012");
        assertThat(result.getFirst().unitCost()).isNull();
        assertThat(result.getFirst().transactionAmount()).isEqualByComparingTo("0");
        assertThat(result.getFirst().itemCode()).isNull();
        assertThat(result.getFirst().warehouseId()).isEqualTo(1L);
    }

    @Test
    void requiresDocumentDateRangeAndCompanyBeforeQuery() {
        PurchaseMovementRequest filter = request(); filter.setToDate(null);
        assertThatThrownBy(() -> service.find(context, filter)).isInstanceOf(BusinessException.class);
        PurchaseMovementRequest reversed = request(); reversed.setToDate(reversed.getFromDate().minusSeconds(1));
        assertThatThrownBy(() -> service.find(context, reversed)).isInstanceOf(BusinessException.class);
        assertThatThrownBy(() -> service.find(RequestContext.of(0L, "test"), request())).isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void normalizesAllTransactionsAndQueriesOnceWithOverflowSentinel() {
        when(repository.find(eq(137L), any(), eq(50_001), eq(Set.of(-1L)))).thenReturn(List.of());
        service.find(context, request());
        ArgumentCaptor<PurchaseMovementRequest> capture = ArgumentCaptor.forClass(PurchaseMovementRequest.class);
        verify(repository).find(eq(137L), capture.capture(), eq(50_001), eq(Set.of(-1L)));
        assertThat(capture.getValue().getTransactions()).containsExactly("GR", "ADJ-IN", "ADJ-OUT", "TRANSFER");
    }

    @Test
    void refusesTruncatedDatasetAndUnsupportedTransactions() {
        PurchaseMovementRequest invalid = request(); invalid.setTransactions(List.of("GI"));
        assertThatThrownBy(() -> service.find(context, invalid)).isInstanceOf(BusinessException.class);
        verifyNoInteractions(repository);
        when(repository.find(eq(137L), any(), eq(50_001), eq(Set.of(-1L))))
                .thenReturn(Collections.nCopies(50_001, (PurchaseTransactionMovement) null));
        assertThatThrownBy(() -> service.find(context, request())).isInstanceOf(BusinessException.class);
    }

    private PurchaseMovementRequest request() {
        PurchaseMovementRequest request = new PurchaseMovementRequest();
        request.setFromDate(Instant.parse("2026-09-30T17:00:00Z"));
        request.setToDate(Instant.parse("2026-10-31T16:59:59Z"));
        return request;
    }
}
