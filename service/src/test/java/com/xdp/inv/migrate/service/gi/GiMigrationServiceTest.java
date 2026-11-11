package com.xdp.inv.migrate.service.gi;

import com.xdp.inv.migrate.service.gi.GiMigrationService;
import com.xdp.inv.migrate.service.gi.GiRollbackDependencyValidator;
import com.xdp.inv.migrate.service.wac.WacMigrationService;

import com.xdp.inv.migrate.dto.gi.GiAdjustRowRequest;
import com.xdp.inv.migrate.dto.gi.GiAdjustRequest;
import com.xdp.inv.migrate.dto.gi.GiDeleteRequest;
import com.xdp.inv.migrate.dto.gi.GiRegenerateRequest;
import com.xdp.inv.migrate.dto.gi.GiRollbackRequest;

import com.xdp.inv.service.PoReceivingBalanceService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.InvTransactionService;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.handler.transaction.gi.GITransactionHandler;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.migrate.service.inventory.InventoryRollbackTrialService;
import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Savepoint;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import com.xdp.scm_invoice.sdk.api.SharedInvoiceAPI;
import com.xdp.scm_invoice.sdk.dto.ApInvoiceTransactionDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class GiMigrationServiceTest {

    private NamedParameterJdbcTemplate jdbcTemplate;
    private Connection rollbackConnection;
    private GiMigrationService service;
    private GiRollbackDependencyValidator dependencyValidator;
    private SharedInvoiceAPI sharedInvoiceAPI;
    private WacMigrationService wacMigrationService;
    private MdInventoryCatalog mdCatalog;

    @BeforeEach
    void setUp() throws Exception {
        jdbcTemplate = mock(NamedParameterJdbcTemplate.class);
        dependencyValidator = mock(GiRollbackDependencyValidator.class);
        sharedInvoiceAPI = mock(SharedInvoiceAPI.class);
        wacMigrationService = mock(WacMigrationService.class);
        mdCatalog = mock(MdInventoryCatalog.class);
        when(mdCatalog.enrichMigrationItemConfigurations(any(), anyList()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(mdCatalog.enrichCatalogMaps(any(), anyList()))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(wacMigrationService.recalculateHistory(any(), any()))
                .thenReturn(Map.of("status", "success"));
        when(dependencyValidator.validate(any(RequestContext.class), anyLong(), anyString()))
                .thenReturn(new GiRollbackDependencyValidator.ValidationSummary(Map.of(), 0, 0));
        service = new GiMigrationService(jdbcTemplate, mock(PoReceivingBalanceService.class),
                mock(RedisLockService.class), dependencyValidator, sharedInvoiceAPI,
                wacMigrationService, rollbackTrial(), mdCatalog);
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
        when(jdbcTemplate.update(argThat(sql -> sql != null
                && sql.contains("SET status = 1")
                && sql.contains("WHERE company_id = :companyId AND id = :headerId AND status = 5")), anyMap()))
                .thenReturn(1);
    }

    @Test
    void rollback_checkReturnsAffectedDataWithoutWriting() throws Exception {
        GiRollbackRequest request = GiRollbackRequest.builder()
                .key("vip.hieuboy").code("GI-001").check(true).build();

        Map<String, Object> result = service.rollback(RequestContext.of(10L, "tester"), request);

        assertThat(result).containsEntry("checkOnly", true)
                .containsEntry("invHeaderId", 100L)
                .containsEntry("keepDocument", true)
                .containsEntry("mode", "KEEP_FOR_REAPPROVAL")
                .containsEntry("targetStatus", 5)
                .containsEntry("historyRowsExist", false);
        verify(dependencyValidator).validate(argThat(context -> context.getCompanyId().equals(10L) && "tester".equals(context.getRequester())), eq(100L), eq("GI-001"));
        verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.lot_history"), anyMap());
        verify(rollbackConnection).rollback(any(Savepoint.class));
    }

    @Test
    void rollback_withoutHistoryStillMovesVoucherToDraftForReapproval() {
        GiRollbackRequest request = GiRollbackRequest.builder()
                .key("vip.hieuboy").code("GI-001").check(false).build();

        Map<String, Object> result = service.rollback(RequestContext.of(10L, "tester"), request);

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
    void rollbackReleasesActiveGiAllocationBeforeDeletingIt() {
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.item_warehouse_allocation")
                        && sql.contains("header_id = :headerId")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "id", 700L,
                        "item_warehouse_id", 800L,
                        "reserved_quantity", BigDecimal.valueOf(5),
                        "executed_quantity", BigDecimal.valueOf(2),
                        "remaining_quantity", BigDecimal.valueOf(3),
                        "state", "CONFIRMED")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.item_warehouse")
                        && sql.contains("allocated_gi")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "id", 800L,
                        "on_hand", BigDecimal.TEN,
                        "allocated", BigDecimal.valueOf(5),
                        "allocated_so", BigDecimal.valueOf(2),
                        "allocated_gi", BigDecimal.valueOf(3),
                        "available", BigDecimal.valueOf(5))));

        service.rollback(RequestContext.of(10L, "tester"), GiRollbackRequest.builder()
                .key("vip.hieuboy").code("GI-001").check(false).build());

        ArgumentCaptor<SqlParameterSource[]> paramsCaptor =
                ArgumentCaptor.forClass(SqlParameterSource[].class);
        InOrder order = inOrder(jdbcTemplate);
        order.verify(jdbcTemplate).batchUpdate(
                contains("SET allocated_gi = :allocatedGi"), paramsCaptor.capture());
        order.verify(jdbcTemplate).update(
                contains("DELETE FROM scm_inv_service.item_warehouse_allocation"), anyMap());

        SqlParameterSource releasedWarehouse = paramsCaptor.getValue()[0];
        assertThat(releasedWarehouse.getValue("id")).isEqualTo(800L);
        assertThat(releasedWarehouse.getValue("allocatedGi")).isEqualTo(BigDecimal.ZERO);
        assertThat(releasedWarehouse.getValue("allocated")).isEqualTo(BigDecimal.valueOf(2));
        assertThat(releasedWarehouse.getValue("available")).isEqualTo(BigDecimal.valueOf(8));
    }

    @Test
    void rollbackDeletesReleasedAllocationWithoutChangingWarehouseReservation() {
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.item_warehouse_allocation")
                        && sql.contains("header_id = :headerId")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "id", 700L,
                        "item_warehouse_id", 800L,
                        "reserved_quantity", BigDecimal.valueOf(5),
                        "executed_quantity", BigDecimal.valueOf(5),
                        "remaining_quantity", BigDecimal.ZERO,
                        "state", "RELEASED")));

        service.rollback(RequestContext.of(10L, "tester"), GiRollbackRequest.builder()
                .key("vip.hieuboy").code("GI-001").check(false).build());

        verify(jdbcTemplate, never()).batchUpdate(
                contains("SET allocated_gi = :allocatedGi"), any(SqlParameterSource[].class));
        verify(jdbcTemplate).update(
                contains("DELETE FROM scm_inv_service.item_warehouse_allocation"), anyMap());
    }

    @Test
    void rollbackFailsClosedWhenAllocationExceedsWarehouseReservation() {
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.item_warehouse_allocation")
                        && sql.contains("header_id = :headerId")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "id", 700L,
                        "item_warehouse_id", 800L,
                        "reserved_quantity", BigDecimal.valueOf(4),
                        "executed_quantity", BigDecimal.ZERO,
                        "remaining_quantity", BigDecimal.valueOf(4),
                        "state", "HOLD")));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.item_warehouse")
                        && sql.contains("allocated_gi")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "id", 800L,
                        "on_hand", BigDecimal.TEN,
                        "allocated", BigDecimal.valueOf(2),
                        "allocated_so", BigDecimal.ONE,
                        "allocated_gi", BigDecimal.ONE,
                        "available", BigDecimal.valueOf(8))));

        assertThatThrownBy(() -> service.rollback(RequestContext.of(10L, "tester"),
                GiRollbackRequest.builder()
                        .key("vip.hieuboy").code("GI-001").check(false).build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("allocation 700")
                .hasMessageContaining("allocatedGi=1")
                .hasMessageContaining("Cần đối soát allocation trước khi rollback");

        verify(jdbcTemplate, never()).update(
                contains("DELETE FROM scm_inv_service.item_warehouse_allocation"), anyMap());
    }

    @Test
    void rollback_deleteModeRemovesDocumentInForeignKeyOrder() {
        GiRollbackRequest request = GiRollbackRequest.builder()
                .key("vip.hieuboy").code("GI-001").keepDocument(false).check(false).build();

        Map<String, Object> result = service.rollback(RequestContext.of(10L, "tester"), request);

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
    void rollback_deleteModeDryRunReportsImpactWithoutWriting() throws Exception {
        GiRollbackRequest request = GiRollbackRequest.builder()
                .key("vip.hieuboy").code("GI-001").keepDocument(false).check(true).build();

        Map<String, Object> result = service.rollback(RequestContext.of(10L, "tester"), request);

        assertThat(result).containsEntry("checkOnly", true)
                .containsEntry("keepDocument", false)
                .containsEntry("mode", "DELETE_DOCUMENT");
        assertThat(result.get("targetStatus")).isNull();
        assertThat((List<?>) result.get("keptTables")).isEmpty();
        assertThat((List<String>) result.get("deletedDocumentTables"))
                .containsExactly("inv_accounting", "lot_transaction", "inv_transaction", "inv_header");
        verify(jdbcTemplate).update(contains("DELETE FROM scm_inv_service.lot_history"), anyMap());
        verify(rollbackConnection).rollback(any(Savepoint.class));
    }

    @Test
    void rollbackFailsClosedWhenDownstreamDependencyExists() {
        when(dependencyValidator.validate(argThat(context -> context.getCompanyId().equals(10L) && "tester".equals(context.getRequester())), eq(100L), eq("GI-001")))
                .thenThrow(new IllegalStateException(
                        "Không thể rollback/điều chỉnh phiếu GI GI-001: TRANSFER phía sau đã dùng lô LOT-A"));

        assertThatThrownBy(() -> service.rollback(RequestContext.of(10L, "tester"),
                GiRollbackRequest.builder()
                        .key("vip.hieuboy").code("GI-001").check(false).build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TRANSFER phía sau")
                .hasMessageContaining("LOT-A");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void rollbackReturnIsExplicitlyReportedAndUsesSameDependencyValidation() {
        Map<String, Object> giReturn = new java.util.HashMap<>();
        giReturn.put("id", 100L); giReturn.put("code", "GI-RET-001");
        giReturn.put("transaction", "GI"); giReturn.put("trans_type", "GI-RET");
        giReturn.put("ref_code", "GR-001");
        giReturn.put("status", 1);
        when(jdbcTemplate.queryForList(contains("FROM scm_inv_service.inv_header"), anyMap()))
                .thenReturn(List.of(giReturn));

        Map<String, Object> result = service.rollback(RequestContext.of(10L, "tester"),
                GiRollbackRequest.builder()
                        .key("vip.hieuboy").code("GI-RET-001").check(true).build());

        assertThat(result).containsEntry("giReturn", true);
        verify(dependencyValidator).validate(argThat(context -> context.getCompanyId().equals(10L) && "tester".equals(context.getRequester())), eq(100L), eq("GI-RET-001"));
    }

    @Test
    void rollbackReturnIsBlockedWhenOriginalGrHasApInvoice() {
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

        assertThatThrownBy(() -> service.rollback(RequestContext.of(10L, "tester"),
                GiRollbackRequest.builder()
                        .key("vip.hieuboy").code("GI-RET-001").check(true).build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("AP/credit note")
                .hasMessageContaining("GR-001/700");
        verifyNoInteractions(dependencyValidator);
    }

    @Test
    void adjustApprovedGiUsesSameDownstreamDependencyBarrier() {
        when(dependencyValidator.validate(argThat(context -> context.getCompanyId().equals(10L) && "tester".equals(context.getRequester())), eq(100L), eq("GI-001")))
                .thenThrow(new IllegalStateException("ADJ-OUT phía sau đã chạm cùng kho WH-01"));
        GiAdjustRequest request = GiAdjustRequest.builder()
                .key("vip.hieuboy").code("GI-001")
                .items(List.of(GiAdjustRowRequest.builder()
                        .transactionId(200L).newQuantity(BigDecimal.valueOf(2)).build()))
                .build();

        assertThatThrownBy(() -> service.adjust(RequestContext.of(10L, "tester"), request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ADJ-OUT")
                .hasMessageContaining("WH-01");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void deletingLineFromApprovedGiUsesSameDownstreamDependencyBarrier() {
        when(dependencyValidator.validate(argThat(context -> context.getCompanyId().equals(10L) && "tester".equals(context.getRequester())), eq(100L), eq("GI-001")))
                .thenThrow(new IllegalStateException(
                        "TRANSFER phía sau đã dùng lô LOT-A tại kho WH-02"));
        GiAdjustRequest request = GiAdjustRequest.builder()
                .key("vip.hieuboy").code("GI-001")
                .items(List.of(GiAdjustRowRequest.builder()
                        .transactionId(200L).delete(true).build()))
                .build();

        assertThatThrownBy(() -> service.adjust(RequestContext.of(10L, "tester"), request))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("TRANSFER phía sau")
                .hasMessageContaining("LOT-A")
                .hasMessageContaining("WH-02");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void adjustApprovedFifoRollsBackRegeneratesMultipleLotsAndApprovesWithoutGl() {
        InvHeaderRepo headerRepo = mock(InvHeaderRepo.class);
        InvTransactionService transactionService = mock(InvTransactionService.class);
        GITransactionHandler handler = mock(GITransactionHandler.class);
        InvHeaderService headerService = mock(InvHeaderService.class);
        ReflectionTestUtils.setField(service, "invHeaderRepo", headerRepo);
        ReflectionTestUtils.setField(service, "invTransactionService", transactionService);
        ReflectionTestUtils.setField(service, "giTransactionHandler", handler);
        ReflectionTestUtils.setField(service, "invHeaderService", headerService);

        InvHeader draftHeader = new InvHeader();
        draftHeader.setId(100L); draftHeader.setCode("GI-001");
        draftHeader.setTransaction("GI"); draftHeader.setStatus(5);
        when(headerRepo.findByCompanyIdAndCode(10L, "GI-001"))
                .thenReturn(Optional.of(draftHeader));

        LotTransactionDTO oldLayer1 = new LotTransactionDTO();
        oldLayer1.setLotId(501L); oldLayer1.setLotCode("LOT-1");
        oldLayer1.setQuantity(BigDecimal.valueOf(20)); oldLayer1.setUnit("EA");
        oldLayer1.setStatus(5);
        LotTransactionDTO oldLayer2 = new LotTransactionDTO();
        oldLayer2.setLotId(502L); oldLayer2.setLotCode("LOT-2");
        oldLayer2.setQuantity(BigDecimal.valueOf(20)); oldLayer2.setUnit("EA");
        oldLayer2.setStatus(5);
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setId(200L); transaction.setInvHeaderId(100L);
        transaction.setItemId(300L); transaction.setSiteId(40L);
        transaction.setWarehouseId(400L); transaction.setUnit("EA");
        transaction.setUnitBase("EA"); transaction.setQuantity(BigDecimal.valueOf(40));
        transaction.setBaseQuantity(BigDecimal.valueOf(40));
        transaction.setPricingMethod("FIFO");
        transaction.setLotTransactions(List.of(oldLayer1, oldLayer2));
        when(transactionService.getListDTOByHeaderIds(any(), eq(java.util.Set.of(100L))))
                .thenReturn(List.of(transaction));
        when(handler.processSave(any(), same(draftHeader), any())).thenReturn(Collections.emptyMap());

        InvHeaderDTO approvedHeader = new InvHeaderDTO();
        approvedHeader.setId(100L); approvedHeader.setCode("GI-001");
        approvedHeader.setTransaction("GI"); approvedHeader.setStatus(1);
        when(headerService.getById(any(), eq(100L))).thenReturn(approvedHeader);

        Map<String, Object> result = service.adjust(RequestContext.of(10L, "tester"),
                GiAdjustRequest.builder()
                        .key("vip.hieuboy").code("GI-001")
                        .items(List.of(GiAdjustRowRequest.builder()
                                .transactionId(200L).newQuantity(BigDecimal.valueOf(100)).build()))
                        .build());

        ArgumentCaptor<TransactionRequest<InvTransactionDTO>> requestCaptor =
                ArgumentCaptor.forClass(TransactionRequest.class);
        verify(handler).processSave(any(), same(draftHeader), requestCaptor.capture());
        InvTransactionDTO regenerated = requestCaptor.getValue().getTransactions().getFirst();
        assertThat(regenerated.getQuantity()).isEqualByComparingTo("100");
        assertThat(regenerated.getBaseQuantity()).isEqualByComparingTo("100");
        assertThat(regenerated.getLotId()).isNull();
        assertThat(regenerated.getLotMasterDTOs()).hasSize(2);
        verify(headerService).processCalculationOnlyForPos(
                any(), same(approvedHeader), eq(5));
        assertThat(result).containsEntry("pricingPipeline", "GI_CANONICAL_SAVE_AND_APPROVE")
                .containsEntry("glSynced", false);
    }

    @Test
    void adjustApprovedManualSpecificCostKeepsExactLotAndAcceptsManualPrice() {
        InvHeaderRepo headerRepo = mock(InvHeaderRepo.class);
        InvTransactionService transactionService = mock(InvTransactionService.class);
        GITransactionHandler handler = mock(GITransactionHandler.class);
        InvHeaderService headerService = mock(InvHeaderService.class);
        ReflectionTestUtils.setField(service, "invHeaderRepo", headerRepo);
        ReflectionTestUtils.setField(service, "invTransactionService", transactionService);
        ReflectionTestUtils.setField(service, "giTransactionHandler", handler);
        ReflectionTestUtils.setField(service, "invHeaderService", headerService);

        InvHeader draftHeader = new InvHeader();
        draftHeader.setId(100L); draftHeader.setCode("GI-001");
        draftHeader.setTransaction("GI"); draftHeader.setStatus(5);
        when(headerRepo.findByCompanyIdAndCode(10L, "GI-001"))
                .thenReturn(Optional.of(draftHeader));

        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setId(200L); transaction.setInvHeaderId(100L);
        transaction.setItemId(300L); transaction.setSiteId(40L);
        transaction.setWarehouseId(400L); transaction.setLocationId(450L);
        transaction.setUnit("EA"); transaction.setUnitBase("EA");
        transaction.setQuantity(BigDecimal.valueOf(5));
        transaction.setBaseQuantity(BigDecimal.valueOf(5));
        transaction.setPricingMethod("MANUAL_SPECIFIC_COST");
        transaction.setUnitCost(BigDecimal.TEN);
        when(transactionService.getListDTOByHeaderIds(any(), eq(java.util.Set.of(100L))))
                .thenReturn(List.of(transaction));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("FROM scm_inv_service.lot_master")
                        && sql.contains("WHERE company_id = :companyId AND id = :lotId")), anyMap()))
                .thenReturn(List.of(Map.of(
                        "id", 503L, "code", "LOT-3", "item_id", 300L,
                        "site_id", 40L, "warehouse_id", 400L, "location_id", 450L,
                        "unit", "EA", "unit_cost", BigDecimal.valueOf(12),
                        "available", BigDecimal.valueOf(50), "status", 1)));
        when(handler.processSave(any(), same(draftHeader), any())).thenReturn(Collections.emptyMap());
        InvHeaderDTO approvedHeader = new InvHeaderDTO();
        approvedHeader.setId(100L); approvedHeader.setCode("GI-001");
        approvedHeader.setTransaction("GI"); approvedHeader.setStatus(1);
        when(headerService.getById(any(), eq(100L))).thenReturn(approvedHeader);

        service.adjust(RequestContext.of(10L, "tester"), GiAdjustRequest.builder()
                .key("vip.hieuboy").code("GI-001")
                .items(List.of(GiAdjustRowRequest.builder()
                        .transactionId(200L).newQuantity(BigDecimal.valueOf(8))
                        .newLotId(503L).newUnitCost(BigDecimal.valueOf(15)).build()))
                .build());

        ArgumentCaptor<TransactionRequest<InvTransactionDTO>> requestCaptor =
                ArgumentCaptor.forClass(TransactionRequest.class);
        verify(handler).processSave(any(), same(draftHeader), requestCaptor.capture());
        InvTransactionDTO regenerated = requestCaptor.getValue().getTransactions().getFirst();
        assertThat(regenerated.getLotId()).isEqualTo(503L);
        assertThat(regenerated.getUnitCost()).isEqualByComparingTo("15");
        assertThat(regenerated.getLotMasterDTOs()).singleElement().satisfies(selected -> {
            assertThat(selected.getId()).isEqualTo(503L);
            assertThat(selected.getQuantity()).isEqualByComparingTo("8");
            assertThat(selected.getUnitCost()).isEqualByComparingTo("15");
        });
    }

    @Test
    void adjustRejectsNonPositiveQuantityBeforeAnyDatabaseWrite() {
        assertThatThrownBy(() -> service.adjust(RequestContext.of(10L, "tester"),
                GiAdjustRequest.builder()
                        .key("vip.hieuboy").code("GI-001")
                        .items(List.of(GiAdjustRowRequest.builder()
                                .transactionId(200L).newQuantity(BigDecimal.valueOf(-1)).build()))
                        .build()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("phải lớn hơn 0")
                .hasMessageContaining("delete=true");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void adjustDraftGiRegeneratesTransactionPreviouslyAllocatedAcrossMultipleLots() {
        GITransactionHandler handler = stubDraftGiWithMultiLotTransaction();

        GiAdjustRequest request = GiAdjustRequest.builder()
                .key("vip.hieuboy").code("GI-001")
                .items(List.of(GiAdjustRowRequest.builder()
                        .transactionId(200L).newQuantity(BigDecimal.valueOf(3)).build()))
                .build();

        Map<String, Object> result = service.adjust(RequestContext.of(10L, "tester"), request);

        ArgumentCaptor<TransactionRequest<InvTransactionDTO>> requestCaptor =
                ArgumentCaptor.forClass(TransactionRequest.class);
        verify(handler).processSave(any(), any(InvHeader.class), requestCaptor.capture());
        InvTransactionDTO regenerated = requestCaptor.getValue().getTransactions().getFirst();
        assertThat(regenerated.getQuantity()).isEqualByComparingTo("3");
        assertThat(regenerated.getLotId()).isNull();
        assertThat(regenerated.getLotMasterDTOs()).hasSize(2);
        assertThat(result).containsEntry("pricingPipeline", "GI_CANONICAL_SAVE")
                .containsEntry("glSynced", false);
    }

    @Test
    void adjustGiDeleteRemovesAllLotChildrenBeforeTransactionEvenWhenTransactionLotIdIsNull() {
        GITransactionHandler handler = stubDraftGiWithMultiLotTransaction();

        service.adjust(RequestContext.of(10L, "tester"),
                GiAdjustRequest.builder()
                        .key("vip.hieuboy").code("GI-001")
                        .items(List.of(GiAdjustRowRequest.builder()
                                .transactionId(200L).delete(true).build()))
                        .build());

        ArgumentCaptor<TransactionRequest<InvTransactionDTO>> requestCaptor =
                ArgumentCaptor.forClass(TransactionRequest.class);
        verify(handler).processSave(any(), any(InvHeader.class), requestCaptor.capture());
        assertThat(requestCaptor.getValue().getTransactions()).isEmpty();
        assertThat(requestCaptor.getValue().getDeleteIds()).containsExactly(200L);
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

        assertThatThrownBy(() -> service.delete(RequestContext.of(10L, "tester"),
                GiDeleteRequest.builder()
                        .key("vip.hieuboy").code("GI-001").build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("vẫn còn history tồn kho")
                .hasMessageContaining("lot_history");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void deleteFailsClosedWhenActiveAllocationHasNegativeRemainingQuantity() {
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

        assertThatThrownBy(() -> service.delete(RequestContext.of(10L, "tester"),
                GiDeleteRequest.builder()
                        .key("vip.hieuboy").code("GI-001").build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("allocation 700")
                .hasMessageContaining("âm=-1");
        verify(jdbcTemplate, never()).update(anyString(), anyMap());
    }

    @Test
    void rollbackFinishesWithSharedAuthoritativeWacEngine() {
        when(jdbcTemplate.queryForList(contains("item_site_history"), anyMap(), eq(Long.class)))
                .thenReturn(List.of(20L));
        when(jdbcTemplate.queryForList(argThat(sql -> sql != null
                        && sql.contains("SELECT id,item_id,site_id FROM scm_inv_service.item_site")), anyMap()))
                .thenReturn(List.of(Map.of("id", 20L, "item_id", 30L, "site_id", 40L)));

        service.rollback(RequestContext.of(10L, "tester"),
                GiRollbackRequest.builder()
                        .key("vip.hieuboy").code("GI-001").check(false).build());

        verify(wacMigrationService).recalculateHistory(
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

        service.regenerate(RequestContext.of(10L, "tester"),
                GiRegenerateRequest.builder()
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

        assertThatThrownBy(() -> service.regenerate(RequestContext.of(10L, "tester"),
                GiRegenerateRequest.builder()
                        .key("vip.hieuboy").code("GI-001").build()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("không hợp lệ")
                .hasMessageContaining("Toàn bộ transaction được rollback");
    }

    private GITransactionHandler stubDraftGiWithMultiLotTransaction() {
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

        InvHeaderRepo headerRepo = mock(InvHeaderRepo.class);
        InvTransactionService transactionService = mock(InvTransactionService.class);
        GITransactionHandler handler = mock(GITransactionHandler.class);
        ReflectionTestUtils.setField(service, "invHeaderRepo", headerRepo);
        ReflectionTestUtils.setField(service, "invTransactionService", transactionService);
        ReflectionTestUtils.setField(service, "giTransactionHandler", handler);

        InvHeader draftHeader = new InvHeader();
        draftHeader.setId(100L); draftHeader.setCode("GI-001");
        draftHeader.setTransaction("GI"); draftHeader.setStatus(5);
        when(headerRepo.findByCompanyIdAndCode(10L, "GI-001"))
                .thenReturn(Optional.of(draftHeader));

        LotTransactionDTO first = new LotTransactionDTO();
        first.setLotId(501L); first.setLotCode("LOT-1");
        first.setQuantity(BigDecimal.valueOf(2)); first.setUnit("EA"); first.setStatus(5);
        LotTransactionDTO second = new LotTransactionDTO();
        second.setLotId(502L); second.setLotCode("LOT-2");
        second.setQuantity(BigDecimal.valueOf(3)); second.setUnit("EA"); second.setStatus(5);
        InvTransactionDTO transaction = new InvTransactionDTO();
        transaction.setId(200L); transaction.setInvHeaderId(100L);
        transaction.setItemId(300L); transaction.setSiteId(40L);
        transaction.setWarehouseId(400L); transaction.setUnit("EA");
        transaction.setUnitBase("EA"); transaction.setQuantity(BigDecimal.valueOf(5));
        transaction.setBaseQuantity(BigDecimal.valueOf(5)); transaction.setPricingMethod("FIFO");
        transaction.setLotTransactions(List.of(first, second));
        when(transactionService.getListDTOByHeaderIds(any(), eq(Set.of(100L))))
                .thenReturn(List.of(transaction));
        when(handler.processSave(any(), same(draftHeader), any())).thenReturn(Collections.emptyMap());
        return handler;
    }
    private InventoryRollbackTrialService rollbackTrial() throws Exception {
        DataSource source = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        rollbackConnection = connection;
        when(source.getConnection()).thenReturn(connection);
        when(connection.getAutoCommit()).thenReturn(false);
        when(connection.setSavepoint()).thenReturn(mock(Savepoint.class));
        return new InventoryRollbackTrialService(source);
    }}
