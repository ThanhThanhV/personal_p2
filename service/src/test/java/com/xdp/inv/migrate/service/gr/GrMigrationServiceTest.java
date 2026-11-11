package com.xdp.inv.migrate.service.gr;

import com.xdp.inv.migrate.service.gr.GrMigrationService;
import com.xdp.inv.migrate.service.grpo.GrPoMigrationService;

import com.xdp.inv.migrate.dto.gr.GrAdjustRowRequest;
import com.xdp.inv.migrate.dto.gr.GrAdjustRequest;
import com.xdp.inv.migrate.dto.gr.GrRollbackRequest;
import com.xdp.inv.migrate.dto.gr.GrUsedLotScanRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoCheckRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoResyncRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoRollbackRequest;
import com.xdp.inv.migrate.dto.grpo.GrPoSyncRequest;

import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.migrate.service.inventory.InventoryRollbackService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GrMigrationServiceTest {

    private NamedParameterJdbcTemplate jdbcTemplate;
    private PoReceivingBalanceService poReceivingBalanceService;
    private GrMigrationService grMigrationService;
    private InventoryRollbackService inventoryRollbackService;
    private GrPoMigrationService grPoMigrationService;
    private MdInventoryCatalog mdCatalog;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
        poReceivingBalanceService = mock(PoReceivingBalanceService.class);
        inventoryRollbackService = mock(InventoryRollbackService.class);
        mdCatalog = mock(MdInventoryCatalog.class);
        when(mdCatalog.enrichMigrationItemConfigurations(any(), anyList()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(mdCatalog.enrichCatalogMaps(any(), anyList()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        grMigrationService = new GrMigrationService(jdbcTemplate, poReceivingBalanceService,
                inventoryRollbackService, mdCatalog);
        grPoMigrationService = mock(GrPoMigrationService.class);
        @SuppressWarnings("unchecked")
        ObjectProvider<GrPoMigrationService> provider = mock(ObjectProvider.class);
        when(provider.getIfAvailable()).thenReturn(grPoMigrationService);
        ReflectionTestUtils.setField(grMigrationService, "grPoMigrationServiceProvider", provider);
    }

    @Test
    void commonFacadeRoutesAllGrPoMigrationOperationsToPoAdapter() {
        RequestContext context = RequestContext.of(137L, "tester");
        GrPoCheckRequest check = GrPoCheckRequest.builder().build();
        GrPoSyncRequest sync = GrPoSyncRequest.builder().build();
        GrPoResyncRequest resync = GrPoResyncRequest.builder().build();
        GrAdjustRequest adjust = GrAdjustRequest.builder()
                .code("GR-PO-001").items(List.of()).build();
        GrPoRollbackRequest rollback = GrPoRollbackRequest.builder()
                .codes(List.of("GR-PO-001")).build();
        when(grPoMigrationService.check(context, check)).thenReturn(List.of());
        when(grPoMigrationService.sync(context, sync)).thenReturn(Map.of("operation", "sync"));
        when(grPoMigrationService.resync(context, resync)).thenReturn(Map.of("operation", "resync"));
        when(grPoMigrationService.adjust(context, adjust)).thenReturn(Map.of("operation", "adjust"));
        when(grPoMigrationService.rollback(context, rollback)).thenReturn(List.of());
        when(jdbcTemplate.queryForList(contains("SELECT code"), anyMap(), eq(String.class)))
                .thenReturn(List.of("GR-PO-001"));

        grMigrationService.check(context, check);
        assertThat(grMigrationService.sync(context, sync)).containsEntry("operation", "sync");
        assertThat(grMigrationService.resync(context, resync)).containsEntry("operation", "resync");
        assertThat(grMigrationService.adjust(context, adjust)).containsEntry("operation", "adjust");
        grMigrationService.rollback(context, rollback);

        verify(grPoMigrationService).check(context, check);
        verify(grPoMigrationService).sync(context, sync);
        verify(grPoMigrationService).resync(context, resync);
        verify(grPoMigrationService).adjust(context, adjust);
        verify(grPoMigrationService).rollback(context, rollback);
    }

    @Test
    @DisplayName("Điều chỉnh GR nội bộ chặn GR-PO trước mọi thao tác ghi")
    void adjustInternalGr_failsClosedForGrPo_beforeAnyWrite() {
        RequestContext context = RequestContext.of(137L, "tester");
        GrAdjustRequest request = GrAdjustRequest.builder()
                .code("GR-PO-001")
                .items(List.of(GrAdjustRowRequest.builder()
                        .transactionId(1001L)
                        .newQuantity(java.math.BigDecimal.valueOf(2))
                        .newUnitCost(java.math.BigDecimal.valueOf(50))
                        .build()))
                .build();
        Map<String, Object> header = new HashMap<>();
        header.put("id", 10L);
        header.put("code", "GR-PO-001");
        header.put("status", 1);
        header.put("application", "scm_po_service");
        header.put("transaction", "GR-PO");
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header ih"), anyMap()))
                .thenReturn(List.of(header));

        assertThatThrownBy(() -> grMigrationService.adjustInternalGr(context, request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("phải được điều chỉnh nguồn PO trước")
                .hasMessageContaining("không được điều chỉnh trực tiếp từ dữ liệu INV");

        verify(jdbcTemplate, never()).update(anyString(), anyMap());
        verify(jdbcTemplate, never()).batchUpdate(anyString(), any(SqlParameterSource[].class));
    }

    @Test
    void internalGrDownstreamBarrierAlsoBlocksIncreaseMovement() {
        Map<String, Object> movement = new HashMap<>();
        movement.put("source_transaction_id", 500L);
        movement.put("document_code", "TRANSFER-0002");
        movement.put("document_type", "TRANSFER");
        movement.put("movement_date", "2026-08-29");
        movement.put("command", "INCREASE");
        movement.put("quantity", new BigDecimal("4"));
        movement.put("item_id", 10L);
        movement.put("item_site_id", 20L);
        movement.put("warehouse_id", 30L);
        when(jdbcTemplate.queryForList(anyString(), anyMap())).thenReturn(List.of(movement));

        Map<Long, List<String>> errors = grMigrationService.findUnsafeDownstreamMovements(
                137L, Set.of(500L));

        assertThat(errors.get(500L).getFirst())
                .contains("TRANSFER-0002")
                .contains("biến động=INCREASE")
                .contains("số lượng=4");
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sql.capture(), anyMap());
        assertThat(sql.getValue()).doesNotContain("UPPER(later_history.command) = 'DECREASE'");
    }

    @Test
    void scanUsedLotsIncludesTransferV2AndScopesEveryJoinByCompany() {
        when(jdbcTemplate.queryForList(anyString(), anyMap())).thenReturn(List.of());

        grMigrationService.scanUsedLots(RequestContext.of(10L, "test-user"),
                GrUsedLotScanRequest.builder().build());

        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        verify(jdbcTemplate).queryForList(sql.capture(), anyMap());
        assertThat(sql.getValue())
                .contains("'TRANSFER'")
                .contains("lt.company_id = ih.company_id")
                .contains("lt.inv_header_id = ih.id")
                .contains("LEFT JOIN scm_inv_service.inv_transaction it")
                .contains("it.company_id = lt.company_id")
                .contains("lm.company_id = lt.company_id")
                .contains("it.id IS NULL OR it.status <> 0")
                .contains("lt.status <> 0");
        assertThat(sql.getValue()).doesNotContain("scm_inv_service.item ");
    }

    @Test
    void scanUsedLotsFiltersByMdIdsBeforeLimitAndSkipsSqlWhenMdHasNoMatch() {
        RequestContext context = RequestContext.of(10L, "test-user");
        when(mdCatalog.itemIdsForSqlLike(context, null, "A%_"))
                .thenReturn(Set.of(101L, 102L));
        when(jdbcTemplate.queryForList(anyString(), anyMap())).thenReturn(List.of());
        grMigrationService.scanUsedLots(context, GrUsedLotScanRequest.builder().itemCode("A%_").build());
        verify(jdbcTemplate).queryForList(argThat(sql -> sql.contains("lm.item_id IN (:itemIds)")
                && sql.indexOf("lm.item_id IN (:itemIds)") < sql.indexOf("LIMIT 200")),
                argThat((Map<String, ?> params) -> Set.of(101L, 102L).equals(params.get("itemIds"))));
        when(mdCatalog.itemIdsForSqlLike(context, null, "NO-MATCH")).thenReturn(Set.of());
        assertThat(grMigrationService.scanUsedLots(context,
                GrUsedLotScanRequest.builder().itemCode("NO-MATCH").build())).isEmpty();
        verify(jdbcTemplate, times(1)).queryForList(anyString(), anyMap());
    }

    @Test
    void internalRollbackDelegatesTheEntireBatchToTheSharedReplayBoundary() {
        RequestContext context = RequestContext.of(137L, "tester");
        List<String> codes = List.of("GR-JUNE", "GR-JULY");
        List<Map<String, Object>> expected = List.of(Map.of("status", "success", "replayAllPeriods", true));
        when(inventoryRollbackService.rollback(context, codes, InventoryRollbackService.Kind.GR, true, true))
                .thenReturn(expected);
        assertThat(grMigrationService.rollbackInternalGr(context, GrRollbackRequest.builder()
                .codes(codes).check(true).keepDocument(true).build())).isSameAs(expected);
        verify(inventoryRollbackService).rollback(context, codes, InventoryRollbackService.Kind.GR, true, true);
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void mixedGrRequestUsesOneAtomicReplayInsteadOfTwoIndependentPreviews() {
        RequestContext context = RequestContext.of(137L, "tester");
        List<String> codes = List.of("GR-JUNE", "GR-PO-JUNE");
        List<Map<String, Object>> expected = List.of(Map.of("replayAllPeriods", true));
        when(grPoMigrationService.rollbackGr(context, codes, true, false, InventoryRollbackService.Kind.ANY_GR))
                .thenReturn(expected);
        assertThat(grMigrationService.rollback(context, GrRollbackRequest.builder()
                .codes(codes).check(true).keepDocument(false).build())).isSameAs(expected);
        verify(grPoMigrationService).rollbackGr(context, codes, true, false, InventoryRollbackService.Kind.ANY_GR);
        verifyNoInteractions(inventoryRollbackService);
    }
}
