package com.xdp.inv.migrate.service.grpo;

import com.xdp.inv.handler.sync.gr.GrSyncHandler;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import com.xdp.scm_po.sdk.api.SharedGrTransactionAPI;
import com.xdp.scm_po.sdk.api.SharedRefUsagePoAPI;
import com.xdp.scm_po.sdk.dto.GrHeaderDTO;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GrPoMigrationReferenceSupportTest {

    @Test
    void usageSourceReferencesAreFetchedInChunksAndPreserveExactQuantity() {
        Set<Long> ids = new LinkedHashSet<>();
        for (long id = 1; id <= 401; id++) {
            ids.add(id);
        }
        when(transactions.getByIds(eq(context), anySet())).thenAnswer(call -> {
            Set<Long> batch = call.getArgument(1);
            assertTrue(batch.size() <= 200);
            return batch.stream().map(id -> GrTransactionDTO.builder().id(id)
                    .quantity(new BigDecimal("9007199254740993.123456789012")).unit("EA").build()).toList();
        });

        Map<Long, Map<String, Object>> rows = service.sourceLinesByIds(context, ids);

        assertEquals(401, rows.size());
        assertEquals(new BigDecimal("9007199254740993.123456789012"), rows.get(1L).get("quantity"));
        verify(transactions, times(3)).getByIds(eq(context), anySet());
        verifyNoInteractions(jdbc, headers, usages);
    }
    private final RequestContext context = RequestContext.of(137L, "tester");
    private final SharedGrHeaderAPI headers = mock(SharedGrHeaderAPI.class);
    private final SharedGrTransactionAPI transactions = mock(SharedGrTransactionAPI.class);
    private final SharedRefUsagePoAPI usages = mock(SharedRefUsagePoAPI.class);
    private final GrPoRefService references = mock(GrPoRefService.class);
    private final GrSyncHandler syncHandler = mock(GrSyncHandler.class);
    private final NamedParameterJdbcTemplate jdbc = mock(NamedParameterJdbcTemplate.class);
    private final GrPoMigrationReferenceSupport service = new GrPoMigrationReferenceSupport(
            headers, transactions, usages, references, syncHandler, jdbc);

    @BeforeEach
    void beginSynchronization() {
        TransactionSynchronizationManager.initSynchronization();
    }

    @AfterEach
    void clearSynchronization() {
        TransactionSynchronizationManager.clearSynchronization();
    }

    private void complete(int status) {
        TransactionSynchronizationManager.getSynchronizations().forEach(sync -> sync.afterCompletion(status));
    }

    private GrHeaderDTO source(boolean auto) {
        return GrHeaderDTO.builder().id(10L).status(STATUS_APPROVED).code("GR-01")
                .transType(TransactionType.GR_PO.getValue()).syncAuto(auto).inventorySynced(true)
                .documentDate(Instant.parse("2026-08-15T00:00:00Z"))
                .totalAmount(new BigDecimal("123.4500")).build();
    }

    private RefUsagePoDTO usage(String type, String target, long id) {
        return RefUsagePoDTO.builder().sourceType(TransactionType.GR.getValue()).sourceCode("GR-01")
                .sourceTransId(100L).targetType(type).targetCode(target).targetTransId(id)
                .quantity(new BigDecimal("9")).unit("EA").build();
    }

    @Test
    void sourceMappingPreservesDecimalsDatesAndDoesNotFilterSyncedOrManual() {
        when(headers.getByCodes(any(), eq(Set.of("GR-01")))).thenReturn(List.of(source(false)));
        Map<String, Object> row = service.sourceHeaders(137L, Set.of("GR-01")).getFirst();
        assertEquals(new BigDecimal("123.4500"), row.get("total_amount"));
        assertEquals(Date.from(Instant.parse("2026-08-15T00:00:00Z")), row.get("document_date"));
        assertEquals(false, row.get("sync_auto"));
        assertEquals(true, row.get("inventory_synced"));
        verifyNoInteractions(jdbc);
    }

    @Test
    void sourceLinesUseActiveLineApiAndKeepGrWithoutPoReference() {
        when(headers.inventoryReferences(any(), isNull(), isNull(), eq(0), eq(200))).thenReturn(List.of(source(true)));
        when(transactions.inventoryLines(any(), eq(Set.of("GR-01")))).thenReturn(List.of(
                GrTransactionDTO.builder().id(100L).headerId(10L).quantity(new BigDecimal("10")).unit("EA").build()));
        Map<String, Object> line = service.sourceLines(137L, List.of(10L)).getFirst();
        assertEquals(new BigDecimal("10"), line.get("quantity"));
        assertNull(line.get("ref_header_code"));
        assertNull(line.get("ref_id"));
        verify(transactions, never()).getByHeaderId(any(), anyLong());
        verifyNoInteractions(jdbc, usages);
    }

    @Test
    void draftUsesRuntimeHandlerAndWritesNoMigrationStockOrUsage() {
        when(headers.getByCode(any(), eq("GR-01"))).thenReturn(source(false));
        when(transactions.inventoryLines(any(), anySet())).thenReturn(List.of(GrTransactionDTO.builder().id(100L).build()));
        when(syncHandler.processSync(any(), any(), any(io.vertx.core.json.JsonArray.class))).thenReturn(Map.of("status", "success"));
        service.syncDraft(context, "GR-01");
        ArgumentCaptor<InvHeaderDTO> payload = ArgumentCaptor.forClass(InvHeaderDTO.class);
        verify(syncHandler).processSync(eq(context), payload.capture(), any(io.vertx.core.json.JsonArray.class));
        assertEquals(false, payload.getValue().getSyncAuto());
        assertEquals(TransactionType.GR_PO.getValue(), payload.getValue().getTransType());
        verifyNoInteractions(jdbc, usages);
    }

    @Test
    void draftHandlerFailureIsNotReportedAsSuccess() {
        when(headers.getByCode(any(), anyString())).thenReturn(source(false));
        when(syncHandler.processSync(any(), any(), any(io.vertx.core.json.JsonArray.class))).thenReturn(Map.of("status", "error"));
        assertThrows(BusinessException.class, () -> service.syncDraft(context, "GR-01"));
    }

    @Test
    void commitAndRollbackReportDifferentAutoSyncMarkers() {
        service.attempt(context, List.of("GR-01", "GR-01", "GR-02"));
        verify(headers, never()).updateInventorySync(any(), anyString(), anyBoolean());
        complete(TransactionSynchronization.STATUS_COMMITTED);
        verify(headers).updateInventorySync(context, "GR-01", true);
        verify(headers).updateInventorySync(context, "GR-02", true);
    }

    @Test
    void syncFailureMarksSourceFalseAndStillAttemptsOtherSource() {
        doThrow(new IllegalStateException("network failure")).when(headers).updateInventorySync(context, "GR-01", false);
        service.attempt(context, List.of("GR-01", "GR-02"));
        complete(TransactionSynchronization.STATUS_ROLLED_BACK);
        verify(headers).updateInventorySync(context, "GR-01", false);
        verify(headers).updateInventorySync(context, "GR-02", false);
    }

    @Test
    void draftCommitDoesNotMarkApprovedButRollbackMarksUnsynced() {
        service.draftAttempt(context, "GR-01");
        complete(TransactionSynchronization.STATUS_COMMITTED);
        verify(headers).updateInventorySync(context, "GR-01", false);
        complete(TransactionSynchronization.STATUS_ROLLED_BACK);
        verify(headers, times(2)).updateInventorySync(context, "GR-01", false);
        verify(headers, never()).updateInventorySync(any(), anyString(), eq(true));
    }

    @Test
    void fullSourceRepairRejectsManualPartialAndKeepsLegacyAutoCompatible() {
        Map<String, Object> auto = Map.of("code", "GR-01", "sync_auto", true);
        Map<String, Object> manual = Map.of("code", "GR-01", "sync_auto", false);
        assertTrue(service.automaticReceipt(auto, Map.of("code", "GR-01")));
        assertFalse(service.automaticReceipt(manual, Map.of("code", "GR-01")));
        assertFalse(service.automaticReceipt(auto, Map.of("code", "GR-01", "data", Map.of(GR_PO_MANUAL, true))));
        assertFalse(service.automaticReceipt(auto, Map.of("code", "GR-01", "data", Map.of(GR_PO_SYNC_AUTO, false))));
        assertFalse(service.automaticReceipt(auto, Map.of("code", "INV-01")));
        BusinessException error = assertThrows(BusinessException.class,
                () -> service.requireAutomaticReceipt(manual, Map.of("code", "GR-01")));
        assertTrue(error.getMessage().contains("Phiếu thủ công hoặc nhập một phần"));
    }

    @Test
    void resyncDoesNotExpandManualNineToSourceTen() {
        when(headers.getByCodes(any(), anySet())).thenReturn(List.of(source(false)));
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(
                Map.of("id", 20L, "code", "GR-01", "status", STATUS_APPROVED, "total_amount", new BigDecimal("9"))));
        GrPoMigrationReferenceSupport.Comparison result = service.compare(context, List.of("GR-01"));
        assertTrue(result.rows().isEmpty());
        assertEquals(List.of("GR-01"), result.skipped());
        verifyNoInteractions(transactions, usages);
    }

    @Test
    void resyncNeverPostsDraftOrPendingReceipt() {
        when(headers.getByCodes(any(), anySet())).thenReturn(List.of(source(true)));
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(
                Map.of("id", 20L, "code", "GR-01", "status", STATUS_PENDING)));
        assertEquals(List.of("GR-01"), service.compare(context, List.of("GR-01")).skipped());
        verifyNoInteractions(transactions, usages);
    }

    @Test
    void rollbackReleasesExactReceiptAndRestoresUsageOnLocalRollback() {
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(
                Map.of("code", "INV-01", "target_trans_id", 101L, "ref_header_code", "GR-01")));
        RefUsagePoDTO own = usage(TransactionType.INV_GR.getValue(), "INV-01", 101L);
        when(usages.inventoryUsages(context, Set.of("GR-01"))).thenReturn(List.of(
                own, usage(TransactionType.INV_GR.getValue(), "INV-02", 102L),
                usage(TransactionType.INV_GR.getValue(), "INV-01", 103L),
                usage(TransactionType.GI.getValue(), "INV-01", 101L)));
        assertEquals(Set.of("GR-01"), service.releaseReceipts(context, List.of(20L)));
        verify(usages).releaseOther(context, List.of(own));
        verify(usages, never()).processSaveOther(any(), anyList());
        complete(TransactionSynchronization.STATUS_ROLLED_BACK);
        verify(usages).processSaveOther(context, List.of(own));
        verify(headers, never()).updateInventorySync(any(), anyString(), anyBoolean());
    }

    @Test
    void rollbackCommitMarksActualSourceNotWarehouseReceiptCode() {
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(
                Map.of("code", "INV-01", "target_trans_id", 101L, "ref_header_code", "GR-01")));
        service.releaseReceipts(context, List.of(20L));
        complete(TransactionSynchronization.STATUS_COMMITTED);
        verify(headers).updateInventorySync(context, "GR-01", false);
        verify(headers, never()).updateInventorySync(eq(context), eq("INV-01"), anyBoolean());
    }
    private org.springframework.jdbc.core.namedparam.MapSqlParameterSource usageRow() {
        return new org.springframework.jdbc.core.namedparam.MapSqlParameterSource()
                .addValue("companyId", 137L).addValue("updateBy", "tester")
                .addValue("sourceType", TransactionType.GR.getValue()).addValue("sourceCode", "GR-01")
                .addValue("sourceTransId", 100L).addValue("targetType", TransactionType.INV_GR.getValue())
                .addValue("targetCode", "GR-01").addValue("targetTransId", 101L)
                .addValue("targetItemId", 1L).addValue("invHeaderId", 20L)
                .addValue("quantity", new BigDecimal("10")).addValue("unit", "EA");
    }

    private void localReceiptLines() {
        org.springframework.jdbc.core.JdbcTemplate local = mock(org.springframework.jdbc.core.JdbcTemplate.class);
        when(jdbc.getJdbcTemplate()).thenReturn(local);
        when(local.execute(org.mockito.ArgumentMatchers.<org.springframework.jdbc.core.ConnectionCallback<
                List<com.xdp.scm_inv.sdk.dto.InvTransactionDTO>>>any())).thenReturn(List.of(
                com.xdp.scm_inv.sdk.dto.InvTransactionDTO.builder().id(101L).headerCode("GR-01")
                        .refId(100L).refHeaderCode("GR-01").quantity(new BigDecimal("10")).unit("EA").build()));
    }

    @Test
    void batchSyncValidatesBeforeApiWriteAndCompensatesOnFailure() {
        localReceiptLines();
        service.writeUsage(List.of(usageRow()));
        org.mockito.InOrder order = inOrder(references, usages);
        order.verify(references).validate(any(), any(), anyList());
        ArgumentCaptor<List<RefUsagePoDTO>> refs = ArgumentCaptor.captor();
        order.verify(usages).processSaveOther(any(), refs.capture());
        assertEquals(new BigDecimal("10"), refs.getValue().getFirst().getQuantity());
        assertEquals(101L, refs.getValue().getFirst().getTargetTransId());
        assertEquals(1L, refs.getValue().getFirst().getTargetItemId());
        complete(TransactionSynchronization.STATUS_ROLLED_BACK);
        verify(usages).releaseOther(any(), eq(refs.getValue()));
    }

    @Test
    void overLimitOrReservedDraftRejectsBatchBeforeUsageIsWritten() {
        localReceiptLines();
        doThrow(new BusinessException(ValidationCode.gr_po_reference_reserved)).when(references)
                .validate(any(), any(), anyList());
        assertThrows(BusinessException.class, () -> service.writeUsage(List.of(usageRow())));
        verifyNoInteractions(usages);
    }

    @Test
    void resyncRestoresExactPreviousUsageIfLocalTransactionRollsBack() {
        localReceiptLines();
        RefUsagePoDTO previous = usage(TransactionType.INV_GR.getValue(), "GR-01", 101L);
        RefUsagePoDTO updated = usage(TransactionType.INV_GR.getValue(), "GR-01", 101L);
        updated.setQuantity(new BigDecimal("10"));
        when(references.toUsages(anyList())).thenReturn(List.of(updated));
        when(usages.inventoryUsages(context, Set.of("GR-01"))).thenReturn(List.of(
                previous, usage(TransactionType.INV_GR.getValue(), "INV-02", 102L)));
        service.refreshUsage(context, Set.of(20L));
        verify(usages).processSaveOther(context, List.of(updated));
        complete(TransactionSynchronization.STATUS_ROLLED_BACK);
        org.mockito.InOrder order = inOrder(usages);
        order.verify(usages).inventoryUsages(context, Set.of("GR-01"));
        order.verify(usages).processSaveOther(context, List.of(updated));
        order.verify(usages).releaseOther(context, List.of(updated));
        order.verify(usages).processSaveOther(context, List.of(previous));
    }

    @Test
    void comparePreservesSourceAndLocalQuantitiesAndRejectsDuplicateReferences() {
        when(headers.getByCodes(any(), anySet())).thenReturn(List.of(source(true)));
        when(headers.inventoryReferences(any(), isNull(), isNull(), eq(0), eq(200))).thenReturn(List.of(source(true)));
        when(transactions.inventoryLines(any(), anySet())).thenReturn(List.of(GrTransactionDTO.builder()
                .id(100L).headerId(10L).quantity(new BigDecimal("10")).unit("EA").build()));
        when(jdbc.queryForList(anyString(), anyMap())).thenReturn(List.of(
                Map.of("id", 20L, "code", "GR-01", "status", STATUS_APPROVED, "total_amount", new BigDecimal("9"))))
                .thenReturn(List.of(
                        Map.of("id", 101L, "inv_header_id", 20L, "ref_id", 100L, "ref_header_code", "GR-01",
                                "quantity", new BigDecimal("9"), "unit", "EA"),
                        Map.of("id", 102L, "inv_header_id", 20L, "ref_id", 100L, "ref_header_code", "GR-01",
                                "quantity", BigDecimal.ONE, "unit", "EA")));
        GrPoMigrationReferenceSupport.Comparison comparison = service.compare(context, List.of("GR-01"));
        assertEquals(new BigDecimal("10"), comparison.rows().getFirst().get("source_quantity"));
        assertEquals(new BigDecimal("9"), comparison.rows().getFirst().get("inv_quantity"));
        assertEquals(102L, comparison.extraRows().getFirst().get("inv_transaction_id"));
        ArgumentCaptor<String> query = ArgumentCaptor.forClass(String.class);
        verify(jdbc, times(2)).queryForList(query.capture(), anyMap());
        assertTrue(query.getAllValues().stream().noneMatch(sql -> sql.contains("scm_po_service.")));
    }

    @Test
    void resyncMustCountOtherDraftsBeforeRewritingOfficialUsage() {
        localReceiptLines();
        doThrow(new BusinessException(ValidationCode.gr_po_reference_reserved)).when(references)
                .validate(any(), any(), anyList());
        assertThrows(BusinessException.class, () -> service.refreshUsage(context, Set.of(20L)));
        verifyNoInteractions(usages);
    }

}
