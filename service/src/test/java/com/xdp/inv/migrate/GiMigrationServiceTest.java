package com.xdp.inv.migrate;

import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.InvTransactionService;
import com.xdp.inv.handler.transaction.gi.GITransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_invoice.sdk.api.SharedInvoiceAPI;
import com.xdp.scm_invoice.sdk.dto.ApInvoiceTransactionDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GiMigrationServiceTest {

    private NamedParameterJdbcTemplate jdbcTemplate;
    private GiMigrationService service;
    private GiRollbackDependencyValidator dependencyValidator;
    private SharedInvoiceAPI sharedInvoiceAPI;
    private WacMigrationService wacMigrationService;

    @BeforeEach
    void setUp() {
        jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
        dependencyValidator = mock(GiRollbackDependencyValidator.class);
        sharedInvoiceAPI = mock(SharedInvoiceAPI.class);
        wacMigrationService = mock(WacMigrationService.class);
        when(wacMigrationService.recalculateWacHistory(any(), any()))
                .thenReturn(Map.of("status", "success"));
        when(dependencyValidator.validate(anyLong(), anyLong(), anyString()))
                .thenReturn(new GiRollbackDependencyValidator.ValidationSummary(Map.of(), 0, 0));
        service = new GiMigrationService(jdbcTemplate, mock(PoReceivingBalanceService.class),
                mock(RedisLockService.class), dependencyValidator, sharedInvoiceAPI,
                wacMigrationService);
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header"), anyMap()))
                .thenReturn(List.of(Map.of("id", 100L, "code", "GI-001", "transaction", "GI", "status", 1)));
        when(jdbcTemplate.queryForList(contains("item_warehouse_history"), anyMap(), eq(Long.class)))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(contains("item_site_history"), anyMap(), eq(Long.class)))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(contains("lot_history"), anyMap(), eq(Long.class)))
                .thenReturn(Collections.emptyList());
        when(jdbcTemplate.queryForList(contains("ref_usage"), anyMap(), eq(String.class)))
                .thenReturn(Collections.emptyList());
    }

    @Test
    void rollbackGi_checkReturnsAffectedDataWithoutWriting() {
        MigrateRequest.RollbackGiRequest request = MigrateRequest.RollbackGiRequest.builder()
                .key("vip.hieuboy").code("GI-001").check(true).build();

        Map<String, Object> result = service.rollbackGi(RequestContext.of(10L, "tester"), request);

        assertThat(result).containsEntry("checkOnly", true)
                .containsEntry("invHeaderId", 100L)
                .containsEntry("keepDocument", true)
                .containsEntry("mode", "KEEP_FOR_REAPPROVAL")
                .containsEntry("targetStatus", 5)
                .containsEntry("historyRowsExist", false);
        verify(dependencyValidator).validate(10L, 100L, "GI-001");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void rollbackGi_withoutHistoryStillMovesVoucherToDraftForReapproval() {
        MigrateRequest.RollbackGiRequest request = MigrateRequest.RollbackGiRequest.builder()
                .key("vip.hieuboy").code("GI-001").check(false).build();

        Map<String, Object> result = service.rollbackGi(RequestContext.of(10L, "tester"), request);

        assertThat(result).containsEntry("checkOnly", false)
                .containsEntry("targetStatus", 5)
                .containsEntry("readyForRegenerationOrApproval", true);
        verify(jdbcTemplate).update(contains("UPDATE scm_inv_service.inv_header SET status = 5"), anyMap());
        verify(jdbcTemplate).update(contains("UPDATE scm_inv_service.inv_transaction SET status = 1"), anyMap());
        verify(jdbcTemplate).update(contains("UPDATE scm_inv_service.lot_transaction SET status = 5"), anyMap());
        verify(jdbcTemplate).update(contains("UPDATE scm_inv_service.inv_accounting SET status = 5"), anyMap());
        verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.item_warehouse_allocation"), anyMap());
    }

    @Test
    void rollbackGi_deleteModeRemovesDocumentInForeignKeyOrder() {
        MigrateRequest.RollbackGiRequest request = MigrateRequest.RollbackGiRequest.builder()
                .key("vip.hieuboy").code("GI-001").keepDocument(false).check(false).build();

        Map<String, Object> result = service.rollbackGi(RequestContext.of(10L, "tester"), request);

        assertThat(result).containsEntry("checkOnly", false)
                .containsEntry("keepDocument", false)
                .containsEntry("mode", "DELETE_DOCUMENT")
                .containsEntry("readyForRegenerationOrApproval", false);
        assertThat(result.get("targetStatus")).isNull();

        verify(jdbcTemplate, never()).update(contains("UPDATE scm_inv_service.inv_header SET status = 5"), anyMap());
        InOrder deletionOrder = inOrder(jdbcTemplate);
        deletionOrder.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.inv_accounting"), anyMap());
        deletionOrder.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.lot_transaction"), anyMap());
        deletionOrder.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.inv_transaction"), anyMap());
        deletionOrder.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.inv_header"), anyMap());
    }

    @Test
    void rollbackGi_deleteModeDryRunReportsImpactWithoutWriting() {
        MigrateRequest.RollbackGiRequest request = MigrateRequest.RollbackGiRequest.builder()
                .key("vip.hieuboy").code("GI-001").keepDocument(false).check(true).build();

        Map<String, Object> result = service.rollbackGi(RequestContext.of(10L, "tester"), request);

        assertThat(result).containsEntry("checkOnly", true)
                .containsEntry("keepDocument", false)
                .containsEntry("mode", "DELETE_DOCUMENT");
        assertThat(result.get("targetStatus")).isNull();
        assertThat((List<?>) result.get("keptTables")).isEmpty();
        assertThat((List<String>) result.get("deletedDocumentTables"))
                .containsExactly("inv_accounting", "lot_transaction", "inv_transaction", "inv_header");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void rollbackGiFailsClosedWhenDownstreamDependencyExists() {
        when(dependencyValidator.validate(10L, 100L, "GI-001"))
                .thenThrow(new IllegalStateException(
                        "Không thể rollback/điều chỉnh phiếu GI GI-001: TRANSFER phía sau đã dùng lô LOT-A"));

        assertThatThrownBy(() -> service.rollbackGi(RequestContext.of(10L, "tester"),
                MigrateRequest.RollbackGiRequest.builder()
                        .key("vip.hieuboy").code("GI-001").check(false).build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TRANSFER phía sau")
                .hasMessageContaining("LOT-A");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void rollbackGiReturnIsExplicitlyReportedAndUsesSameDependencyValidation() {
        Map<String, Object> giReturn = new java.util.HashMap<>();
        giReturn.put("id", 100L); giReturn.put("code", "GI-RET-001");
        giReturn.put("transaction", "GI"); giReturn.put("trans_type", "GI-RET");
        giReturn.put("ref_code", "GR-001");
        giReturn.put("status", 1);
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header"), anyMap()))
                .thenReturn(List.of(giReturn));

        Map<String, Object> result = service.rollbackGi(RequestContext.of(10L, "tester"),
                MigrateRequest.RollbackGiRequest.builder()
                        .key("vip.hieuboy").code("GI-RET-001").check(true).build());

        assertThat(result).containsEntry("giReturn", true);
        verify(dependencyValidator).validate(10L, 100L, "GI-RET-001");
    }

    @Test
    void rollbackGiReturnIsBlockedWhenOriginalGrHasApInvoice() {
        Map<String, Object> giReturn = new java.util.HashMap<>();
        giReturn.put("id", 100L); giReturn.put("code", "GI-RET-001");
        giReturn.put("transaction", "GI"); giReturn.put("trans_type", "GI-RET");
        giReturn.put("ref_code", "GR-001"); giReturn.put("status", 1);
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header"), anyMap()))
                .thenReturn(List.of(giReturn));
        when(jdbcTemplate.queryForList(contains("SELECT DISTINCT ref_id"), anyMap(), eq(Long.class)))
                .thenReturn(List.of(700L));
        ApInvoiceTransactionDTO invoice = new ApInvoiceTransactionDTO();
        invoice.setGrHeaderCode("GR-001");
        invoice.setRefTransactionId(700L);
        when(sharedInvoiceAPI.getApInvoiceTransactionByGR(any(), eq(java.util.Set.of("GR-001"))))
                .thenReturn(List.of(invoice));

        assertThatThrownBy(() -> service.rollbackGi(RequestContext.of(10L, "tester"),
                MigrateRequest.RollbackGiRequest.builder()
                        .key("vip.hieuboy").code("GI-RET-001").check(true).build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("AP/credit note")
                .hasMessageContaining("GR-001/700");
        verifyNoInteractions(dependencyValidator);
    }

    @Test
    void adjustApprovedGiUsesSameDownstreamDependencyBarrier() {
        when(dependencyValidator.validate(10L, 100L, "GI-001"))
                .thenThrow(new IllegalStateException("ADJ-OUT phía sau đã chạm cùng kho WH-01"));
        MigrateRequest.AdjustGiRequest request = MigrateRequest.AdjustGiRequest.builder()
                .key("vip.hieuboy").code("GI-001")
                .items(List.of(MigrateRequest.AdjustGiRequest.AdjustGiItem.builder()
                        .transactionId(200L).newQuantity(2D).build()))
                .build();

        assertThatThrownBy(() -> service.adjustGiData(RequestContext.of(10L, "tester"), request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ADJ-OUT")
                .hasMessageContaining("WH-01");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void deletingLineFromApprovedGiUsesSameDownstreamDependencyBarrier() {
        when(dependencyValidator.validate(10L, 100L, "GI-001"))
                .thenThrow(new IllegalStateException(
                        "TRANSFER phía sau đã dùng lô LOT-A tại kho WH-02"));
        MigrateRequest.AdjustGiRequest request = MigrateRequest.AdjustGiRequest.builder()
                .key("vip.hieuboy").code("GI-001")
                .items(List.of(MigrateRequest.AdjustGiRequest.AdjustGiItem.builder()
                        .transactionId(200L).delete(true).build()))
                .build();

        assertThatThrownBy(() -> service.adjustGiData(RequestContext.of(10L, "tester"), request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TRANSFER phía sau")
                .hasMessageContaining("LOT-A")
                .hasMessageContaining("WH-02");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void adjustGiBlocksDirectMutationWhenTransactionWasAllocatedAcrossMultipleLots() {
        stubDraftGiWithMultiLotTransaction();

        MigrateRequest.AdjustGiRequest request = MigrateRequest.AdjustGiRequest.builder()
                .key("vip.hieuboy").code("GI-001")
                .items(List.of(MigrateRequest.AdjustGiRequest.AdjustGiItem.builder()
                        .transactionId(200L).newQuantity(3D).build()))
                .build();

        assertThatThrownBy(() -> service.adjustGiData(RequestContext.of(10L, "tester"), request))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("nhiều lot_transaction")
                .hasMessageContaining("rollback phiếu về nháp")
                .hasMessageContaining("regenerate GI");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void adjustGiDeleteRemovesAllLotChildrenBeforeTransactionEvenWhenTransactionLotIdIsNull() {
        stubDraftGiWithMultiLotTransaction();

        service.adjustGiData(RequestContext.of(10L, "tester"),
                MigrateRequest.AdjustGiRequest.builder()
                        .key("vip.hieuboy").code("GI-001")
                        .items(List.of(MigrateRequest.AdjustGiRequest.AdjustGiItem.builder()
                                .transactionId(200L).delete(true).build()))
                        .build());

        InOrder deletionOrder = inOrder(jdbcTemplate);
        deletionOrder.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.inv_accounting"), anyMap());
        deletionOrder.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.lot_history"), anyMap());
        deletionOrder.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.lot_transaction"), anyMap());
        deletionOrder.verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.inv_transaction"), anyMap());
    }

    @Test
    void deleteDraftGiFailsClosedWhenApprovedInventoryHistoryStillExists() {
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header"), anyMap()))
                .thenReturn(List.of(Map.of(
                        "id", 100L, "code", "GI-001", "transaction", "GI", "status", 5)));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT source_table,history_id FROM")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "source_table", "lot_history", "history_id", 900L)));

        assertThatThrownBy(() -> service.deleteGi(RequestContext.of(10L, "tester"),
                MigrateRequest.DeleteGiRequest.builder()
                        .key("vip.hieuboy").code("GI-001").build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("vẫn còn history tồn kho")
                .hasMessageContaining("lot_history");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void deleteGiFailsClosedWhenActiveAllocationHasNegativeRemainingQuantity() {
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header"), anyMap()))
                .thenReturn(List.of(Map.of(
                        "id", 100L, "code", "GI-001", "transaction", "GI", "status", 5)));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("reserved_quantity, executed_quantity, remaining_quantity")
                        && sql.contains("header_id = :headerId")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "id", 700L,
                        "item_warehouse_id", 800L,
                        "reserved_quantity", java.math.BigDecimal.ONE,
                        "executed_quantity", java.math.BigDecimal.valueOf(2),
                        "remaining_quantity", java.math.BigDecimal.valueOf(-1),
                        "state", "HOLD")));

        assertThatThrownBy(() -> service.deleteGi(RequestContext.of(10L, "tester"),
                MigrateRequest.DeleteGiRequest.builder()
                        .key("vip.hieuboy").code("GI-001").build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("allocation 700")
                .hasMessageContaining("âm=-1");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void rollbackGiFinishesWithSharedAuthoritativeWacEngine() {
        when(jdbcTemplate.queryForList(contains("item_site_history"), anyMap(), eq(Long.class)))
                .thenReturn(List.of(20L));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT id,item_id,site_id FROM scm_inv_service.item_site")), anyMap()))
                .thenReturn(List.of(Map.of("id", 20L, "item_id", 30L, "site_id", 40L)));

        service.rollbackGi(RequestContext.of(10L, "tester"),
                MigrateRequest.RollbackGiRequest.builder()
                        .key("vip.hieuboy").code("GI-001").check(false).build());

        verify(wacMigrationService).recalculateWacHistory(
                argThat(context -> context.getCompanyId().equals(10L)
                        && context.getRequester().equals("tester")),
                argThat(request -> Boolean.TRUE.equals(request.getUseProd())
                        && Boolean.FALSE.equals(request.getCheck())
                        && request.getTargets().size() == 1
                        && request.getTargets().getFirst().getItemId().equals(30L)
                        && request.getTargets().getFirst().getSiteId().equals(40L)));
    }

    @Test
    void regenerateGiPreservesSpecificLotInputAndDelegatesToNormalGiSaveFlow() {
        InvHeaderRepo headerRepo = mock(InvHeaderRepo.class);
        InvTransactionService transactionService = mock(InvTransactionService.class);
        GITransactionHandler handler = mock(GITransactionHandler.class);
        ReflectionTestUtils.setField(service, "invHeaderRepo", headerRepo);
        ReflectionTestUtils.setField(service, "invTransactionService", transactionService);
        ReflectionTestUtils.setField(service, "giTransactionHandler", handler);

        InvHeader header = new InvHeader();
        header.setId(100L); header.setCode("GI-001"); header.setTransaction("GI"); header.setStatus(5);
        when(headerRepo.findByCompanyIdAndCode(10L, "GI-001")).thenReturn(Optional.of(header));

        LotTransactionDTO oldLot = new LotTransactionDTO();
        oldLot.setLotId(501L); oldLot.setLotCode("LOT-A"); oldLot.setQuantity(java.math.BigDecimal.valueOf(3));
        oldLot.setUnit("EA"); oldLot.setUnitCost(java.math.BigDecimal.TEN); oldLot.setStatus(5);
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setId(200L); transaction.setInvHeaderId(100L);
        transaction.setLotTransactions(List.of(oldLot));
        when(transactionService.getListDTOByHeaderIds(any(), eq(java.util.Set.of(100L))))
                .thenReturn(List.of(transaction));
        when(handler.processSave(any(), same(header), any())).thenReturn(Map.of());

        service.regenerateGiData(RequestContext.of(10L, "tester"),
                MigrateRequest.RegenerateGiRequest.builder()
                        .key("vip.hieuboy").code("GI-001").build());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<TransactionRequest<InvTransactionDTO>> requestCaptor =
                ArgumentCaptor.forClass(TransactionRequest.class);
        verify(handler).processSave(any(), same(header), requestCaptor.capture());
        TransactionRequest<InvTransactionDTO> saveRequest = requestCaptor.getValue();
        assertThat(saveRequest.isShowError()).isTrue();
        assertThat(saveRequest.getTransactions()).containsExactly(transaction);
        assertThat(transaction.getCheckId()).isEqualTo(200L);
        assertThat(transaction.getLotMasterDTOs()).singleElement().satisfies(selected -> {
            assertThat(selected.getId()).isEqualTo(501L);
            assertThat(selected.getCode()).isEqualTo("LOT-A");
            assertThat(selected.getQuantity()).isEqualByComparingTo("3");
            assertThat(selected.getUnit()).isEqualTo("EA");
        });
    }

    @Test
    void regenerateGiFailsAndRollsBackWhenNormalGiSaveReturnsValidationMessages() {
        InvHeaderRepo headerRepo = mock(InvHeaderRepo.class);
        InvTransactionService transactionService = mock(InvTransactionService.class);
        GITransactionHandler handler = mock(GITransactionHandler.class);
        ReflectionTestUtils.setField(service, "invHeaderRepo", headerRepo);
        ReflectionTestUtils.setField(service, "invTransactionService", transactionService);
        ReflectionTestUtils.setField(service, "giTransactionHandler", handler);

        InvHeader header = new InvHeader();
        header.setId(100L); header.setCode("GI-001"); header.setTransaction("GI"); header.setStatus(5);
        when(headerRepo.findByCompanyIdAndCode(10L, "GI-001")).thenReturn(Optional.of(header));
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setId(200L); transaction.setInvHeaderId(100L);
        when(transactionService.getListDTOByHeaderIds(any(), eq(java.util.Set.of(100L))))
                .thenReturn(List.of(transaction));
        when(handler.processSave(any(), same(header), any()))
                .thenReturn(Map.of(200L, List.of(new InfoMessageDTO())));

        assertThatThrownBy(() -> service.regenerateGiData(RequestContext.of(10L, "tester"),
                MigrateRequest.RegenerateGiRequest.builder()
                        .key("vip.hieuboy").code("GI-001").build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("không hợp lệ")
                .hasMessageContaining("Toàn bộ transaction được rollback");
    }

    private void stubDraftGiWithMultiLotTransaction() {
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header"), anyMap()))
                .thenReturn(List.of(Map.of(
                        "id", 100L, "code", "GI-001", "transaction", "GI", "status", 5,
                        "site_id", 40L)));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("COALESCE(it.pricing_method")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "id", 200L,
                        "item_id", 300L,
                        "warehouse_id", 400L,
                        "quantity", java.math.BigDecimal.valueOf(5),
                        "unit_cost", java.math.BigDecimal.TEN,
                        "total_amount", java.math.BigDecimal.valueOf(50),
                        "actual_unit_cost", java.math.BigDecimal.TEN,
                        "pricing_method", "FIFO",
                        "standard_cost", java.math.BigDecimal.TEN)));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT lt.inv_transaction_id, lt.lot_id")), anyMap()))
                .thenReturn(List.of(
                        Map.of("inv_transaction_id", 200L, "lot_id", 501L),
                        Map.of("inv_transaction_id", 200L, "lot_id", 502L)));
    }
}
