package com.xdp.inv.wms.operation.service;

import java.util.function.Function;
import java.util.stream.Collectors;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.service.GiDoReferenceService;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.operation.dto.WmsPickingPlanLineRequest;
import com.xdp.inv.wms.operation.dto.WmsPickingPlanRequest;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskLineDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskRequest;
import com.xdp.inv.wms.operation.handler.process_save.WmsTaskProcessSaveHandler;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.model.WmsTransferExecution;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingIssueLinkRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.operation.repository.WmsTransferExecutionRepo;
import com.xdp.inv.wms.operation.service.command.WmsTaskCommandService;
import com.xdp.inv.wms.operation.service.execution.WmsTaskExecutionService;
import com.xdp.inv.wms.operation.service.inbound.WmsPutAwayTaskService;
import com.xdp.inv.wms.operation.service.outbound.PickingLocationMovementService;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingFulfillmentService;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingStockService;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingTaskService;
import com.xdp.inv.wms.operation.service.query.WmsTaskQueryService;
import com.xdp.inv.wms.operation.service.transfer.TransferLocationMovementService;
import com.xdp.inv.wms.operation.service.transfer.WmsTransferReferenceValidator;
import com.xdp.inv.wms.operation.service.transfer.WmsTransferTaskService;
import com.xdp.inv.wms.operation.service.workflow.WmsTaskWorkflowService;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.function.Supplier;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsTaskServicePickingTest {

    @Mock
    private WmsTaskRepo taskRepo;
    @Mock
    private WmsTaskLineRepo taskLineRepo;
    @Mock
    private WmsPickingExecutionRepo pickingExecutionRepo;
    @Mock
    private WmsPickingIssueLinkRepo pickingIssueLinkRepo;
    @Mock
    private WmsTransferExecutionRepo transferExecutionRepo;
    @Mock
    private WmsRequestHeaderRepo requestHeaderRepo;
    @Mock
    private WmsRequestLineRepo requestLineRepo;
    @Mock
    private WmsRequestFulfillmentRepo requestFulfillmentRepo;
    @Mock
    private ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    @Mock
    private InvHeaderRepo invHeaderRepo;
    @Mock
    private InvTransactionRepo invTransactionRepo;
    @Mock
    private LotTransactionRepo lotTransactionRepo;
    @Mock
    private LotMasterRepo lotMasterRepo;
    @Mock
    private ItemLocationRepo itemLocationRepo;
    @Mock
    private MdInventoryCatalog mdCatalog;
    @Mock
    private WmsConfigService wmsConfigService;
    @Mock
    private WmsGiExecutionPolicyService giExecutionPolicyService;
    @Mock
    private WmsTaskWorkflowService transitionService;
    @Mock
    private RedisLockService redisLockService;
    @Mock
    private TransactionTemplate transactionTemplate;
    @Mock
    private PickingLocationMovementService locationMovementService;
    @Mock
    private TransferLocationMovementService transferLocationMovementService;
    @Mock
    private WmsPickingFulfillmentService pickingFulfillmentService;
    @Mock
    private WmsPutAwayTaskService putAwayLotService;
    @Mock
    private WmsTaskExecutionService taskExecutionService;
    @Mock
    private WmsTaskCommandService taskCommandService;

    private WmsTaskService service;
    private WmsTransferTaskService transferLifecycleService;
    private WmsPickingTaskService requestPickingPlanningService;
    private WmsTaskQueryService taskQueryService;
    private WmsTransferReferenceValidator transferReferenceValidator;
    private RequestContext context;

    @Test
    void taskDetailsResolveSourceAndDestinationFromLocalMasterDataInOneBatch() {
        WmsTask task = WmsTask.builder().id(20L).companyId(1L).taskType("TRANSFER").build();
        WmsTaskLine line = WmsTaskLine.builder().id(30L).itemId(6L).siteId(10L).toSiteId(11L)
                .warehouseId(40L).toWarehouseId(41L).fromLocationId(50L).toLocationId(51L)
                .inventoryLocationId(52L).quantity(BigDecimal.ONE).build();
        WmsTaskLine second = WmsTaskLine.builder().id(31L).itemId(6L).siteId(10L)
                .warehouseId(40L).fromLocationId(50L).quantity(BigDecimal.ONE).build();
        when(mdCatalog.itemsByIds(context, Set.of(6L))).thenReturn(Map.of(
                6L, ItemDTO.builder().id(6L).code("ITEM-LOCAL").name("Hàng nội bộ").build()));
        when(mdCatalog.sitesByIds(context, Set.of(10L, 11L))).thenReturn(Map.of(
                10L, SiteDTO.builder().id(10L).code("SITE-FROM").build(),
                11L, SiteDTO.builder().id(11L).code("SITE-TO").build()));
        when(mdCatalog.warehousesByIds(context, Set.of(40L, 41L))).thenReturn(Map.of(
                40L, WarehouseDTO.builder().id(40L).code("WH-FROM").build(),
                41L, WarehouseDTO.builder().id(41L).code("WH-TO").build()));
        when(mdCatalog.locationsByIds(context, Set.of(50L, 51L, 52L))).thenReturn(Map.of(
                50L, WarehouseLocationDTO.builder().id(50L).code("LOC-FROM").build(),
                51L, WarehouseLocationDTO.builder().id(51L).code("LOC-TO").build(),
                52L, WarehouseLocationDTO.builder().id(52L).code("LOC-INVENTORY").build()));

        WmsTaskDTO response = taskQueryService.mapToDTO(context, task, List.of(line, second));

        assertEquals(2, response.getLines().size());
        WmsTaskLineDTO row = response.getLines().getFirst();
        assertEquals("ITEM-LOCAL", row.getItemCode());
        assertEquals("Hàng nội bộ", row.getItemName());
        assertEquals("SITE-FROM", row.getSiteCode());
        assertEquals("SITE-TO", row.getToSiteCode());
        assertEquals("WH-FROM", row.getWarehouseCode());
        assertEquals("WH-TO", row.getToWarehouseCode());
        assertEquals("LOC-FROM", row.getFromLocationCode());
        assertEquals("LOC-TO", row.getToLocationCode());
        assertEquals("LOC-INVENTORY", row.getInventoryLocationCode());
        assertEquals("ITEM-LOCAL", response.getLines().get(1).getItemCode());
        assertNull(response.getLines().get(1).getToLocationCode());
        verify(mdCatalog).itemsByIds(context, Set.of(6L));
        verify(mdCatalog).sitesByIds(context, Set.of(10L, 11L));
        verify(mdCatalog).warehousesByIds(context, Set.of(40L, 41L));
        verify(mdCatalog).locationsByIds(context, Set.of(50L, 51L, 52L));
    }

    @ParameterizedTest
    @CsvSource({
            "PUT_AWAY,0,item,6403", "PICKING,0,item,6403", "TRANSFER,0,item,6403",
            "PUT_AWAY,1,service,6413", "PICKING,1,service,6413", "TRANSFER,1,service,6413",
            "PUT_AWAY,1,asset,6413", "PICKING,1,asset,6413", "TRANSFER,1,asset,6413"})
    void invalidItemsBlockTaskSubmissionAndApprovalBeforeSourceOrStockChanges(String type, int status, String itemType, String code) {
        WmsTask task = WmsTask.builder().id(20L).companyId(1L).taskType(type)
                .status(ApplicationConstants.STATUS_NEW).state(ApplicationConstants.WmsTaskState.NEW.getCode()).build();
        when(taskRepo.findFirstByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(task));
        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L)).thenReturn(List.of(
                WmsTaskLine.builder().id(30L).itemId(6L).build(),
                WmsTaskLine.builder().id(31L).itemId(6L).build()));
        doCallRealMethod().when(mdCatalog).validateActiveItems(context, Set.of(6L));
        when(mdCatalog.validationItemsByIds(context, Set.of(6L))).thenReturn(Map.of(
                6L, ItemDTO.builder().id(6L).code("ITEM-01").status(status).itemType(itemType).build()));

        BusinessException submitError = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "startRequestLocked", context, 20L));
        assertEquals(code, submitError.getCode());
        task.setStatus(ApplicationConstants.STATUS_PENDING);
        BusinessException approvalError = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "approveAndAutoExecutePlannedTask", context, 20L));
        assertEquals(code, approvalError.getCode());
        assertEquals(ApplicationConstants.STATUS_PENDING, task.getStatus());
        verify(mdCatalog, times(2)).validationItemsByIds(context, Set.of(6L));
        verify(mdCatalog, never()).itemsByIds(any(), any());
        verifyNoInteractions(transitionService, putAwayLotService,
                taskExecutionService, pickingFulfillmentService, locationMovementService, transferLocationMovementService);
        verify(taskRepo, never()).save(any());
        verify(taskLineRepo, never()).saveAll(any());
    }

    @Test
    void taskLinePatchWithoutItemCodeStillChecksPersistedItemStatus() {
        WmsTaskLineDTO dto = WmsTaskLineDTO.builder().id(30L).build();
        WmsTaskLine existing = WmsTaskLine.builder().id(30L).itemId(6L)
                .quantity(BigDecimal.ONE).unit("EA").build();
        Object references = ReflectionTestUtils.invokeMethod(service, "loadTaskLineReferences", context, List.of(dto));
        doCallRealMethod().when(mdCatalog).validateActiveItems(context, Set.of(6L));
        when(mdCatalog.validationItemsByIds(context, Set.of(6L))).thenReturn(Map.of(
                6L, ItemDTO.builder().id(6L).code("ITEM-01").status(0).build()));

        BusinessException error = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "validateTaskLineInputs", context, List.of(dto), references, Map.of(30L, existing)));
        assertEquals("6403", error.getCode());
        verify(mdCatalog).validationItemsByIds(context, Set.of(6L));
        verify(mdCatalog, never()).itemsByIds(any(), any());
    }

    @Test
    void mdStockFlagBlocksTaskSubmissionBeforeWorkflowChanges() {
        when(taskRepo.findFirstByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(
                WmsTask.builder().id(20L).companyId(1L).taskType("PICKING")
                        .status(ApplicationConstants.STATUS_NEW)
                        .state(ApplicationConstants.WmsTaskState.NEW.getCode()).build()));
        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L))
                .thenReturn(List.of(WmsTaskLine.builder().id(30L).itemId(6L).build()));
        doCallRealMethod().when(mdCatalog).validateActiveItems(context, Set.of(6L));
        when(mdCatalog.validationItemsByIds(context, Set.of(6L))).thenReturn(Map.of(
                6L, ItemDTO.builder().id(6L).code("ITEM-01").status(1).itemType("item").stock(false).build()));

        BusinessException error = assertThrows(BusinessException.class,
                () -> ReflectionTestUtils.invokeMethod(service, "startRequestLocked", context, 20L));

        assertEquals("6413", error.getCode());
        verifyNoInteractions(transitionService);
        verify(taskRepo, never()).save(any());
    }

    @Test
    void partialTaskUpdateChecksRetainedLinesAndSkipsItemsBeingReplaced() {
        WmsTaskLineDTO dto = WmsTaskLineDTO.builder().id(30L).itemCode("ACTIVE").build();
        when(mdCatalog.itemsByCodes(context, Set.of("ACTIVE")))
                .thenReturn(Map.of("ACTIVE", ItemDTO.builder().id(7L).code("ACTIVE").status(1).build()));
        Object references = ReflectionTestUtils.invokeMethod(service, "loadTaskLineReferences", context, List.of(dto));
        doCallRealMethod().when(mdCatalog).validateActiveItems(context, Set.of(6L));
        when(mdCatalog.validationItemsByIds(context, Set.of(6L))).thenReturn(Map.of(
                6L, ItemDTO.builder().id(6L).code("INACTIVE").status(0).build()));

        Map<Long, WmsTaskLine> existing = Map.of(
                30L, WmsTaskLine.builder().id(30L).itemId(8L).build(),
                31L, WmsTaskLine.builder().id(31L).itemId(6L).build(),
                32L, WmsTaskLine.builder().id(32L).itemId(6L).build());
        BusinessException error = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "validateTaskLineInputs", context, List.of(dto), references, existing));
        assertEquals("6403", error.getCode());
        verify(mdCatalog).validationItemsByIds(context, Set.of(6L));
        verify(mdCatalog, never()).itemsByIds(any(), any());
    }

    @ParameterizedTest
    @CsvSource({"0,item,6403", "1,service,6413", "1,asset,6413"})
    void taskSaveChecksItemAlreadyResolvedByCode(int status, String type, String code) {
        WmsTaskLineDTO dto = WmsTaskLineDTO.builder().itemCode("ITEM-01").unit("EA")
                .quantity(BigDecimal.ONE).build();
        when(mdCatalog.itemsByCodes(context, Set.of("ITEM-01")))
                .thenReturn(Map.of("ITEM-01", ItemDTO.builder().id(6L).code("ITEM-01").status(status).itemType(type).build()));
        Object references = ReflectionTestUtils.invokeMethod(service, "loadTaskLineReferences", context, List.of(dto));

        BusinessException error = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "validateTaskLineInputs", context, List.of(dto), references, Map.of()));
        assertEquals(code, error.getCode());
        verify(mdCatalog).itemsByCodes(context, Set.of("ITEM-01"));
    }

    @Test
    void approvalAutoExecutesPutAwayFromPersistedTargetWithoutRepeatingLocationCode() {
        WmsTask current = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .status(ApplicationConstants.STATUS_PENDING)
                .state(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode())
                .build();
        WmsTask approved = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode())
                .build();
        WmsTaskLine completed = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .taskId(20L)
                .toLocationId(50L)
                .quantity(new BigDecimal("5"))
                .executedQuantity(new BigDecimal("5"))
                .state(ApplicationConstants.WmsTaskState.COMPLETED.getCode())
                .build();
        WmsTaskLine remaining = WmsTaskLine.builder()
                .id(31L)
                .companyId(1L)
                .taskId(20L)
                .toLocationId(50L)
                .quantity(new BigDecimal("5"))
                .executedQuantity(new BigDecimal("2"))
                .state(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode())
                .build();
        List<WmsTaskLine> lines = List.of(completed, remaining);

        when(taskRepo.findFirstByCompanyIdAndId(1L, 20L))
                .thenReturn(Optional.of(current), Optional.of(approved));
        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L)).thenReturn(lines);
        when(transitionService.approve(context, 20L)).thenReturn(approved);

        ReflectionTestUtils.invokeMethod(
                service,
                "approveAndAutoExecutePlannedTask",
                context,
                20L
        );

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WmsTaskExecutionDTO>> executionsCaptor =
                ArgumentCaptor.forClass(List.class);
        verify(taskExecutionService).execute(eq(context), eq(20L), executionsCaptor.capture());
        List<WmsTaskExecutionDTO> executions = executionsCaptor.getValue();
        assertEquals(1, executions.size());
        assertEquals(31L, executions.get(0).getTaskLineId());
        assertEquals(new BigDecimal("3"), executions.get(0).getActualQuantity());
        assertNull(executions.get(0).getActualLocationCode());
        assertNull(executions.get(0).getToLocationCode());
    }

    @Test
    void skipsPutAwaySourceValidationWhenReferenceIsMissingAndNoSourcesWereLoaded() {
        WmsTaskLine line = WmsTaskLine.builder().build();
        WmsTaskLineDTO dto = WmsTaskLineDTO.builder().build();

        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(
                service,
                "validateAndApplyPutAwaySource",
                line,
                dto,
                Map.of()
        ));
    }

    @Test
    void rejectsMissingPutAwaySourceReferenceWhenSourcesWereLoaded() {
        WmsTaskLine line = WmsTaskLine.builder().id(11L).build();
        WmsTaskLineDTO dto = WmsTaskLineDTO.builder().build();

        assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service,
                "validateAndApplyPutAwaySource",
                line,
                dto,
                Map.of(101L, InvTransaction.builder().id(101L).build())
        ));
    }

    @BeforeEach
    void setUp() {
        transferLifecycleService = new WmsTransferTaskService(
                invHeaderRepo,
                lotTransactionRepo,
                transferExecutionRepo,
                taskRepo,
                taskLineRepo,
                transferLocationMovementService,
                wmsConfigService
        );
        requestPickingPlanningService = new WmsPickingTaskService(
                taskRepo,
                taskLineRepo,
                pickingExecutionRepo,
                requestHeaderRepo,
                requestLineRepo,
                requestFulfillmentRepo,
                itemWarehouseAllocationRepo,
                lotMasterRepo,
                mdCatalog,
                wmsConfigService,
                redisLockService,
                transactionTemplate,
                new WmsPickingStockService(
                        itemLocationRepo, lotMasterRepo, mdCatalog, taskLineRepo, pickingExecutionRepo)
        );
        taskQueryService = new WmsTaskQueryService(
                taskRepo,
                taskLineRepo,
                pickingExecutionRepo,
                requestFulfillmentRepo,
                invHeaderRepo,
                invTransactionRepo,
                lotMasterRepo,
                mdCatalog,
                wmsConfigService
        );
        transferReferenceValidator = new WmsTransferReferenceValidator(
                lotMasterRepo,
                mdCatalog
        );
        service = new WmsTaskService(
                taskRepo,
                taskLineRepo,
                pickingExecutionRepo,
                pickingIssueLinkRepo,
                transferExecutionRepo,
                requestHeaderRepo,
                requestLineRepo,
                requestFulfillmentRepo,
                itemWarehouseAllocationRepo,
                invHeaderRepo,
                invTransactionRepo,
                lotTransactionRepo,
                lotMasterRepo,
                itemLocationRepo,
                mdCatalog,
                wmsConfigService,
                giExecutionPolicyService,
                transitionService,
                List.<WmsTaskProcessSaveHandler>of(),
                redisLockService,
                transactionTemplate,
                locationMovementService,
                transferLocationMovementService,
                pickingFulfillmentService,
                putAwayLotService,
                transferLifecycleService,
                requestPickingPlanningService,
                taskQueryService,
                taskExecutionService,
                taskCommandService,
                transferReferenceValidator,
                new WmsPickingStockService(itemLocationRepo, lotMasterRepo, mdCatalog, taskLineRepo, pickingExecutionRepo),
                mock(GiDoReferenceService.class)
        );
        context = RequestContext.of(1L, "tester");
        lenient().when(mdCatalog.readStockTransactions(any(), any(), eq(true))).thenAnswer(call -> {
            try (Stream<InvTransactionDTO> source = call.getArgument(1)) { return source.toList(); }
        });
        lenient().when(wmsConfigService.getWmsConfig(any()))
                .thenReturn(enabledLogistics());
        lenient().when(giExecutionPolicyService.requiresLocalPicking(
                        any(RequestContext.class),
                        any(InvHeader.class)
                ))
                .thenReturn(true);
        lenient().when(requestFulfillmentRepo.streamAllByCompanyIdAndTaskLineIdIn(
                        any(),
                        any()
                ))
                .thenAnswer(ignored -> Stream.empty());
        lenient().when(redisLockService.execute(any(), any()))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(1)).get());
        lenient().when(redisLockService.executeMultiLock(anyList(), any(), eq(0), eq(0L)))
                .thenAnswer(invocation -> {
                    Supplier<?> action = invocation.getArgument(1);
                    return action != null ? action.get() : null;
                });
        lenient().when(transactionTemplate.execute(any()))
                .thenAnswer(invocation -> ((TransactionCallback<?>) invocation.getArgument(0))
                        .doInTransaction(null));
    }

    @Test
    void markTransferPostedMovesCompletedLedgerToPosted() {
        WmsTransferExecution completed = WmsTransferExecution.builder()
                .id(901L)
                .companyId(1L)
                .invHeaderId(10L)
                .state(ApplicationConstants
                        .WmsTransferExecutionState.COMPLETED.name())
                .build();
        WmsTransferExecution alreadyPosted = WmsTransferExecution.builder()
                .id(902L)
                .companyId(1L)
                .invHeaderId(10L)
                .state(ApplicationConstants
                        .WmsTransferExecutionState.POSTED.name())
                .build();
        when(transferExecutionRepo
                .streamAllByCompanyIdAndInvHeaderId(1L, 10L))
                .thenReturn(Stream.of(completed, alreadyPosted));

        service.markTransferPosted(context, 10L);

        assertEquals(
                ApplicationConstants.WmsTransferExecutionState.POSTED.name(),
                completed.getState()
        );
        verify(transferExecutionRepo).saveAll(List.of(completed));
    }

    @ParameterizedTest
    @ValueSource(strings = {"trn-001", "trn chien"})
    void generatingTransferKeepsExistingLegacyTaskFoundBySourceReference(String sourceCode) {
        InvHeader source = InvHeader.builder()
                .id(10L)
                .companyId(1L)
                .code(sourceCode)
                .transaction(ApplicationConstants.TransactionType.TRN.getValue())
                .status(ApplicationConstants.STATUS_APPROVED)
                .data(Map.of(InvHeader.WMS_TRANSFER_EXECUTION_STATE_KEY, InvHeader.WMS_TRANSFER_RELEASED))
                .build();
        WmsTask existing = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .code("TSK-TRN-" + sourceCode)
                .taskType(ApplicationConstants.WmsTaskType.TRANSFER.getCode())
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .status(ApplicationConstants.STATUS_NEW)
                .build();
        when(invHeaderRepo.findByCompanyIdAndCode(1L, sourceCode)).thenReturn(Optional.of(source));
        when(invHeaderRepo.findByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(source));
        when(taskRepo.streamAllByReference(1L, ApplicationConstants.WmsTaskType.TRANSFER.getCode(), sourceCode))
                .thenAnswer(ignored -> Stream.of(existing));
        when(redisLockService.executeMultiLock(anyList(), any(), eq(2), eq(100L)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(1)).get());

        WmsTaskDTO result = service.generateTransferTask(context, sourceCode);

        assertEquals(20L, result.getId());
        assertEquals("TSK-TRN-" + sourceCode, result.getCode());
        verify(taskRepo, never()).save(any());
        verifyNoInteractions(lotTransactionRepo);
    }

    @Test
    void resolvesRequestPickingSourceCodeToPersistedLocationId() {
        WmsPickingPlanLineRequest selection = new WmsPickingPlanLineRequest();
        selection.setFromLocationCode("BIN-A-01");
        WmsRequestLine requestLine = WmsRequestLine.builder()
                .warehouseId(2L)
                .build();
        WarehouseLocationDTO location = WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE)
                .id(4L)
                .code("BIN-A-01")
                .warehouseId(2L)
                .build();

        requestPickingPlanningService.resolvePickingSelectionLocation(
                selection,
                requestLine,
                Map.of("BIN-A-01", location)
        );

        assertEquals(4L, selection.getFromLocationId());
    }

    @Test
    void rejectsRequestPickingWhenSourceCodeAndIdDoNotMatch() {
        WmsPickingPlanLineRequest selection = new WmsPickingPlanLineRequest();
        selection.setFromLocationCode("BIN-A-01");
        selection.setFromLocationId(5L);
        WmsRequestLine requestLine = WmsRequestLine.builder()
                .warehouseId(2L)
                .build();
        WarehouseLocationDTO location = WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE)
                .id(4L)
                .code("BIN-A-01")
                .warehouseId(2L)
                .build();

        assertThrows(
                BusinessException.class,
                () -> requestPickingPlanningService.resolvePickingSelectionLocation(
                        selection,
                        requestLine,
                        Map.of("BIN-A-01", location)
                )
        );
    }

    @Test
    void cancelReleasedTransferPutsBackMovementAndClosesTask() {
        InvHeader header = InvHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("TRN-001")
                .transaction(ApplicationConstants.TransactionType.TRN.getValue())
                .data(Map.of(
                        InvHeader.WMS_TRANSFER_EXECUTION_STATE_KEY,
                        InvHeader.WMS_TRANSFER_RELEASED
                ))
                .build();
        WmsTransferExecution execution = WmsTransferExecution.builder()
                .id(901L)
                .companyId(1L)
                .invHeaderId(10L)
                .state(ApplicationConstants
                        .WmsTransferExecutionState.COMPLETED.name())
                .build();
        WmsTaskLine line = WmsTaskLine.builder()
                .id(801L)
                .taskId(800L)
                .companyId(1L)
                .refHeaderCode("TRN-001")
                .build();
        WmsTask task = WmsTask.builder()
                .id(800L)
                .companyId(1L)
                .code("TSK-TRN-001")
                .build();

        when(invHeaderRepo.findByCompanyIdAndId(1L, 10L))
                .thenReturn(Optional.of(header));
        when(transferExecutionRepo
                .streamAllByCompanyIdAndInvHeaderId(1L, 10L))
                .thenReturn(Stream.of(execution));
        when(taskLineRepo.findByCompanyIdAndRefHeaderCode(1L, "TRN-001"))
                .thenReturn(List.of(line));
        when(taskRepo.findAllByCompanyIdAndIdIn(1L, Set.of(800L)))
                .thenReturn(List.of(task));

        service.cancelTransferForTrn(context, 10L, "TRN-001");

        verify(transferLocationMovementService).putBack(
                eq(context),
                any(WmsTask.class),
                eq(List.of(execution))
        );
        assertEquals(
                ApplicationConstants.WmsTransferExecutionState.CANCELLED.name(),
                execution.getState()
        );
        assertEquals(
                ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                task.getState()
        );
        assertEquals(
                ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                line.getState()
        );
    }

    @Test
    void generatesPickingTaskForPendingDirectGi() {
        InvHeader directGi = goodsIssue(
                ApplicationConstants.InventoryRequestSource.DIRECT.getCode(),
                ApplicationConstants.STATUS_APPROVED
        );
        InvTransactionDTO transaction = pickingTransaction(101L, new BigDecimal("5"), 100L);

        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GI-001"))
                .thenReturn(Optional.of(directGi));
        when(taskRepo.findByCompanyIdAndCode(1L, "TSK-PICK-GI-001"))
                .thenReturn(Optional.empty());
        when(invTransactionRepo.findStockCandidatesByHeaderId(1L, 10L))
                .thenReturn(Stream.of(transaction));
        mockPhysicalStock(200L, new BigDecimal("5"));
        when(taskRepo.save(any(WmsTask.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(taskLineRepo.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        WmsTaskDTO result = service.generatePickingTask(context, "GI-001");

        assertEquals(ApplicationConstants.WmsTaskType.PICKING.getCode(), result.getTaskType());
        assertEquals(1, result.getLines().size());
        assertEquals(transaction.getQuantity(), result.getLines().getFirst().getQuantity());
        assertEquals(200L, result.getLines().getFirst().getFromLocationId());
    }

    @Test
    void rejectsPickingTaskWhenDirectGiIsNotPending() {
        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GI-001"))
                .thenReturn(Optional.of(goodsIssue(
                        ApplicationConstants.InventoryRequestSource.DIRECT.getCode(),
                        ApplicationConstants.STATUS_NEW
                )));

        assertThrows(
                BusinessException.class,
                () -> service.generatePickingTask(context, "GI-001")
        );
    }

    @Test
    void rejectsLegacyPickingEndpointForGiCreatedFromWmsRequest() {
        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GI-001"))
                .thenReturn(Optional.of(goodsIssue(
                        ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode(),
                        ApplicationConstants.STATUS_APPROVED
                )));

        assertThrows(
                BusinessException.class,
                () -> service.generatePickingTask(context, "GI-001")
        );
    }

    @Test
    void createsRetryTaskAfterPreviousPickingWasCancelled() {
        InvHeader directGi = goodsIssue(
                ApplicationConstants.InventoryRequestSource.DIRECT.getCode(),
                ApplicationConstants.STATUS_APPROVED
        );
        WmsTask cancelledTask = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .code("TSK-PICK-GI-001")
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .state(ApplicationConstants.WmsTaskState.CANCELLED.getCode())
                .status(ApplicationConstants.STATUS_CANCELLED)
                .build();
        InvTransactionDTO transaction = pickingTransaction(101L, new BigDecimal("5"), 100L);

        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GI-001"))
                .thenReturn(Optional.of(directGi));
        when(taskRepo.streamAllByReference(
                1L,
                ApplicationConstants.WmsTaskType.PICKING.getCode(),
                "GI-001"
        )).thenReturn(Stream.of(cancelledTask));
        when(invTransactionRepo.findStockCandidatesByHeaderId(1L, 10L))
                .thenReturn(Stream.of(transaction));
        mockPhysicalStock(200L, new BigDecimal("5"));
        when(taskRepo.save(any(WmsTask.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(taskLineRepo.saveAll(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        WmsTaskDTO result = service.generatePickingTask(context, "GI-001");

        assertTrue(result.getCode().startsWith("TSK-PICK-GI-001-R"));
        assertTrue(result.getCode().length() <= 50);
    }

    @Test
    void splitsPickingPlanAcrossCurrentPhysicalLocationsAfterPutAway() {
        InvHeader directGi = goodsIssue(
                ApplicationConstants.InventoryRequestSource.DIRECT.getCode(),
                ApplicationConstants.STATUS_APPROVED
        );
        InvTransactionDTO transaction = pickingTransaction(101L, new BigDecimal("7"), 100L);
        ItemLocation rackA = physicalStock(200L, 7L, new BigDecimal("4"));
        ItemLocation rackB = physicalStock(300L, 7L, new BigDecimal("6"));
        LotMaster lot = pickingLot();

        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GI-001"))
                .thenReturn(Optional.of(directGi));
        when(invTransactionRepo.findStockCandidatesByHeaderId(1L, 10L))
                .thenReturn(Stream.of(transaction));
        when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                1L, Set.of(2L), Set.of(3L), Set.of(6L)
        )).thenReturn(Stream.of(rackA, rackB));
        when(lotMasterRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(7L)))
                .thenAnswer(invocation -> Stream.of(lot));
        when(taskRepo.save(any(WmsTask.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(taskLineRepo.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        WmsTaskDTO result = service.generatePickingTask(context, "GI-001");

        assertEquals(2, result.getLines().size());
        assertEquals(200L, result.getLines().get(0).getFromLocationId());
        assertEquals(new BigDecimal("4"), result.getLines().get(0).getQuantity());
        assertEquals(300L, result.getLines().get(1).getFromLocationId());
        assertEquals(new BigDecimal("3"), result.getLines().get(1).getQuantity());
    }

    @Test
    void requestPickingSplitsPhysicalLocationsButKeepsWarehouseLevelInventoryBucket() {
        WmsRequestLine requestLine = requestPickingLine(null, new BigDecimal("10"));
        ItemWarehouseAllocation allocation = requestAllocation(
                null,
                new BigDecimal("10")
        );
        mockRequestPickingGeneration(
                requestLine,
                allocation,
                List.of(
                        physicalStock(200L, 7L, new BigDecimal("4")),
                        physicalStock(300L, 7L, new BigDecimal("6"))
                )
        );

        WmsTaskDTO result = service.generatePickingTaskFromRequest(
                context,
                "REQ-GI-001"
        );

        assertEquals(2, result.getLines().size());
        assertEquals(200L, result.getLines().get(0).getFromLocationId());
        assertEquals(300L, result.getLines().get(1).getFromLocationId());
        assertTrue(result.getLines().stream()
                .allMatch(line -> line.getInventoryStockId().equals(600L)));
        assertTrue(result.getLines().stream()
                .allMatch(line -> line.getInventoryLocationId() == null));
    }

    @Test
    void requestPickingAutoResolvesOfficialLocatedLotWithoutPhysicalStock() {
        WmsRequestLine requestLine = requestPickingLine(200L, BigDecimal.ONE);
        requestLine.setLotId(null);
        mockRequestPickingGeneration(requestLine, requestAllocation(200L, BigDecimal.ONE), List.of());
        LotMaster lot = pickingLot();
        lot.setLocationId(200L);
        lot.setStatus(ApplicationConstants.STATUS_ACTIVE);
        when(mdCatalog.locationsByIds(context, Set.of(200L)))
                .thenAnswer(ignored -> Stream.of(WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE).id(200L).code("BIN-01")
                        .warehouseId(3L).isLeaf(true).build()).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        when(lotMasterRepo.streamPickingLots(1L, Set.of(2L), Set.of(3L), Set.of(6L)))
                .thenAnswer(ignored -> Stream.of(lot));
        when(lotMasterRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(7L)))
                .thenAnswer(ignored -> Stream.of(lot));

        WmsTaskLineDTO line = service.generatePickingTaskFromRequest(context, "REQ-GI-001").getLines().getFirst();

        assertEquals(7L, line.getLotId());
        assertEquals("LOT-01", line.getLotCode());
        assertEquals(200L, line.getFromLocationId());
        assertEquals(200L, line.getInventoryLocationId());
        assertEquals(PickingStockSource.OFFICIAL_STOCK, line.getStockSource());
        assertEquals(BigDecimal.ONE, line.getQuantity());
    }

    @ParameterizedTest
    @CsvSource({
            "ycnk chien,false",
            "ycnk chien,true",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA,false",
            "AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA,true"
    })
    void requestPickingGeneratesValidCodeWithoutChangingLegacySourceReferences(
            String requestCode,
            boolean retry
    ) {
        WmsRequestLine requestLine = requestPickingLine(900L, BigDecimal.ONE);
        requestLine.setHeaderCode(requestCode);
        mockRequestPickingGeneration(
                requestCode,
                requestLine,
                requestAllocation(900L, BigDecimal.ONE),
                List.of(physicalStock(300L, 7L, BigDecimal.ONE))
        );
        if (retry) {
            when(taskRepo.streamAllByReference(
                    1L, ApplicationConstants.WmsTaskType.PICKING.getCode(), requestCode
            )).thenAnswer(ignored -> Stream.of(WmsTask.builder()
                    .id(19L)
                    .status(ApplicationConstants.STATUS_CANCELLED)
                    .state(ApplicationConstants.WmsTaskState.CANCELLED.getCode())
                    .build()));
        }

        WmsTaskDTO result = service.generatePickingTaskFromRequest(context, requestCode);

        assertTrue(result.getCode().matches(retry ? "TSK-PICK-10-R[0-9]+" : "TSK-PICK-10"));
        assertEquals(requestCode, result.getLines().getFirst().getRefHeaderCode());
        assertEquals(10L, result.getLines().getFirst().getRequestHeaderId());
        assertEquals(7L, result.getLines().getFirst().getLotId());
        assertEquals(BigDecimal.ONE, result.getLines().getFirst().getQuantity());
    }

    @Test
    void requestPickingUsesPhysicalLocationDifferentFromOfficialInventoryLocation() {
        WmsRequestLine requestLine = requestPickingLine(900L, new BigDecimal("10"));
        ItemWarehouseAllocation allocation = requestAllocation(
                900L,
                new BigDecimal("10")
        );
        mockRequestPickingGeneration(
                requestLine,
                allocation,
                List.of(physicalStock(300L, 7L, new BigDecimal("10")))
        );

        WmsTaskDTO result = service.generatePickingTaskFromRequest(
                context,
                "REQ-GI-001"
        );

        assertEquals(1, result.getLines().size());
        WmsTaskLineDTO line = result.getLines().getFirst();
        assertEquals(300L, line.getFromLocationId());
        assertEquals(900L, line.getInventoryLocationId());
        assertEquals(600L, line.getInventoryStockId());
    }

    @Test
    void requestWithoutLotStillGeneratesPickingWithResolvedPhysicalLot() {
        WmsRequestLine requestLine = requestPickingLine(900L, new BigDecimal("5"));
        requestLine.setLotId(null);
        ItemWarehouseAllocation allocation = requestAllocation(900L, new BigDecimal("5"));
        mockRequestPickingGeneration(requestLine, allocation,
                List.of(physicalStock(300L, 7L, new BigDecimal("5"))));

        WmsTaskDTO result = service.generatePickingTaskFromRequest(context, "REQ-GI-001");

        assertNull(requestLine.getLotId());
        assertNull(allocation.getLotId());
        assertEquals(7L, result.getLines().getFirst().getLotId());
        assertEquals(300L, result.getLines().getFirst().getFromLocationId());
        assertEquals(900L, result.getLines().getFirst().getInventoryLocationId());
    }

    @Test
    void manualRequestPickingScansPhysicalLocationButKeepsOfficialInventoryLocation() {
        WmsRequestLine requestLine = requestPickingLine(900L, new BigDecimal("10"));
        ItemWarehouseAllocation allocation = requestAllocation(
                900L,
                new BigDecimal("10")
        );
        mockRequestPickingGeneration(
                requestLine,
                allocation,
                List.of(physicalStock(300L, 7L, new BigDecimal("10")))
        );
        WmsPickingPlanLineRequest selection = new WmsPickingPlanLineRequest();
        selection.setRequestLineId(101L);
        selection.setFromLocationId(300L);
        selection.setLotId(7L);
        selection.setQuantity(new BigDecimal("6"));
        WmsPickingPlanRequest payload = new WmsPickingPlanRequest();
        payload.setLines(List.of(selection));

        WmsTaskDTO result = service.generatePickingTaskFromRequest(
                context,
                "REQ-GI-001",
                payload
        );

        WmsTaskLineDTO line = result.getLines().getFirst();
        assertEquals(new BigDecimal("6"), line.getQuantity());
        assertEquals(300L, line.getFromLocationId());
        assertEquals(900L, line.getInventoryLocationId());
    }

    @Test
    void rejectsManualPickingFromDirectGiTransactions() {
        WmsTaskRequest request = WmsTaskRequest.builder()
                .header(WmsTaskDTO.builder()
                        .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                        .build())
                .lines(List.of(
                        WmsTaskLineDTO.builder()
                                .refType(ApplicationConstants.WmsRefType.GI.getCode())
                                .refId(101L)
                                .quantity(new BigDecimal("3"))
                                .build(),
                        WmsTaskLineDTO.builder()
                                .refType(ApplicationConstants.WmsRefType.GI.getCode())
                                .refId(102L)
                                .quantity(new BigDecimal("2"))
                                .build()
                ))
                .build();

        assertThrows(
                BusinessException.class,
                () -> service.createTask(context, request)
        );

        verify(invTransactionRepo, never())
                .streamAllByCompanyIdAndIdIn(any(), any());
    }

    @Test
    void manualPutAwayUsesGrTransactionLocationAsSource() {
        ItemDTO item = ItemDTO.builder().id(6L).companyId(1L).code("ITEM-01").build();
        WarehouseDTO warehouse = WarehouseDTO.builder()
                .id(3L).companyId(1L).siteId(2L).code("WH-01").build();
        SiteDTO site = SiteDTO.builder()
                .id(2L).companyId(1L).isLocation(true).build();
        WarehouseLocationDTO sourceLocation = WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE)
                .id(40L).companyId(1L).warehouseId(3L).code("SOURCE").isLeaf(true).build();
        WarehouseLocationDTO targetLocation = WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE)
                .id(50L).companyId(1L).warehouseId(3L).code("TARGET").isLeaf(true).build();
        InvTransaction grTransaction = InvTransaction.builder()
                .id(101L)
                .companyId(1L)
                .invHeaderId(10L)
                .itemId(6L)
                .siteId(2L)
                .warehouseId(3L)
                .locationId(40L)
                .quantity(new BigDecimal("5"))
                .build();
        InvHeader grHeader = InvHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("GR-001")
                .transaction(ApplicationConstants.TransactionType.GR.getValue())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();

        when(invTransactionRepo.findAllByCompanyIdAndIdIn(1L, Set.of(101L)))
                .thenReturn(List.of(grTransaction));
        when(invHeaderRepo.findByCompanyIdAndIdIn(1L, Set.of(10L)))
                .thenReturn(Stream.of(grHeader));
        when(mdCatalog.itemsByCodes(context, Set.of("ITEM-01")))
                .thenReturn(Map.of("ITEM-01", item));
        when(mdCatalog.warehousesByCodes(context, Set.of("WH-01")))
                .thenReturn(Stream.of(warehouse).collect(Collectors.toMap(WarehouseDTO::getCode, Function.identity(), (first, second) -> first)));
        when(mdCatalog.physicalLocationsByCodes(context, Set.of("TARGET")))
                .thenReturn(Stream.of(targetLocation).collect(Collectors.toMap(WarehouseLocationDTO::getCode, Function.identity(), (first, second) -> first)));
        when(mdCatalog.warehousesByIds(context, Set.of(3L)))
                .thenReturn(Stream.of(warehouse).collect(Collectors.toMap(WarehouseDTO::getId, Function.identity(), (first, second) -> first)));
        when(mdCatalog.locationsByIds(context, Set.of(40L, 50L)))
                .thenReturn(Stream.of(sourceLocation, targetLocation).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        when(mdCatalog.sitesByIds(context, Set.of(2L)))
                .thenReturn(Stream.of(site).collect(Collectors.toMap(SiteDTO::getId, Function.identity(), (first, second) -> first)));
        when(taskRepo.save(any(WmsTask.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(taskLineRepo.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        WmsTaskRequest request = WmsTaskRequest.builder()
                .header(WmsTaskDTO.builder()
                        .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                        .build())
                .lines(List.of(WmsTaskLineDTO.builder()
                        .itemCode("ITEM-01")
                        .warehouseCode("WH-01")
                        .toLocationCode("TARGET")
                        .refId(101L)
                        .quantity(new BigDecimal("5"))
                        .unit("EA")
                        .build()))
                .build();

        service.createTask(context, request);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WmsTaskLine>> linesCaptor = ArgumentCaptor.forClass(List.class);
        verify(taskLineRepo).saveAll(linesCaptor.capture());
        assertEquals(40L, linesCaptor.getValue().get(0).getFromLocationId());
        assertEquals(50L, linesCaptor.getValue().get(0).getToLocationId());
        assertEquals("GR-001", linesCaptor.getValue().get(0).getRefHeaderCode());
        assertEquals(ApplicationConstants.WmsRefType.GR.getCode(),
                linesCaptor.getValue().get(0).getRefType());
    }

    @Test
    void generatePutAwayCreatesRetryAfterCancelledTask() {
        InvHeader grHeader = InvHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("GR-001")
                .transaction(ApplicationConstants.TransactionType.GR.getValue())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();
        WmsTask cancelled = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .code(ApplicationConstants.WmsTaskType.PUT_AWAY.getPrefix() + "GR-001")
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .status(ApplicationConstants.STATUS_CANCELLED)
                .state(ApplicationConstants.WmsTaskState.CANCELLED.getCode())
                .build();
        InvTransactionDTO transaction = pickingTransaction(
                101L,
                new BigDecimal("5"),
                null
        );

        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GR-001"))
                .thenReturn(Optional.of(grHeader));
        when(taskRepo.streamAllByReference(
                1L,
                ApplicationConstants.WmsTaskType.PUT_AWAY.getCode(),
                "GR-001"
        )).thenReturn(Stream.of(cancelled));
        when(invTransactionRepo.findStockCandidatesByHeaderId(1L, 10L))
                .thenReturn(Stream.of(transaction));
        when(taskLineRepo.sumAllocatedQuantityByReferenceIds(
                eq(1L),
                eq(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode()),
                any(),
                eq(ApplicationConstants.WmsTaskState.CANCELLED.getCode()),
                eq(Set.of(101L))
        )).thenReturn(Stream.empty());
        when(taskRepo.save(any(WmsTask.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(taskLineRepo.saveAll(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        WmsTaskDTO generated = service.generatePutAwayTask(context, "GR-001");

        assertTrue(generated.getCode().startsWith(
                ApplicationConstants.WmsTaskType.PUT_AWAY.getPrefix() + "GR-001-R"));
        assertEquals(ApplicationConstants.WmsTaskState.NEW.getCode(), generated.getState());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WmsTaskLine>> linesCaptor = ArgumentCaptor.forClass(List.class);
        verify(taskLineRepo).saveAll(linesCaptor.capture());
        assertEquals(new BigDecimal("5"), linesCaptor.getValue().get(0).getQuantity());
        assertEquals(101L, linesCaptor.getValue().get(0).getRefId());
    }

    @Test
    void generatePutAwayReturnsExistingActiveTaskWithoutAllocatingAgain() {
        InvHeader grHeader = InvHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("GR-001")
                .transaction(ApplicationConstants.TransactionType.GR.getValue())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();
        WmsTask active = WmsTask.builder()
                .id(21L)
                .companyId(1L)
                .code(ApplicationConstants.WmsTaskType.PUT_AWAY.getPrefix() + "GR-001-R1")
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .status(ApplicationConstants.STATUS_NEW)
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .build();

        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GR-001"))
                .thenReturn(Optional.of(grHeader));
        when(taskRepo.streamAllByReference(
                1L,
                ApplicationConstants.WmsTaskType.PUT_AWAY.getCode(),
                "GR-001"
        )).thenReturn(Stream.of(active));
        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 21L)).thenReturn(List.of());

        WmsTaskDTO generated = service.generatePutAwayTask(context, "GR-001");

        assertEquals(21L, generated.getId());
        assertEquals(active.getCode(), generated.getCode());
        verify(taskRepo, Mockito.never()).save(any(WmsTask.class));
    }

    @Test
    void rejectsGenericTaskCreateForPickingFromWmsRequest() {
        WmsTaskRequest request = WmsTaskRequest.builder()
                .header(WmsTaskDTO.builder()
                        .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                        .build())
                .lines(List.of(WmsTaskLineDTO.builder()
                        .refType(ApplicationConstants.WmsRefType.GI.getCode())
                        .refId(101L)
                        .quantity(new BigDecimal("5"))
                        .build()))
                .build();

        assertThrows(
                BusinessException.class,
                () -> service.createTask(context, request)
        );
    }

    @Test
    void rejectsRequestLineReferenceBeforeQueryingInventoryTransaction() {
        WmsTaskRequest request = WmsTaskRequest.builder()
                .header(WmsTaskDTO.builder()
                        .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                        .build())
                .lines(List.of(WmsTaskLineDTO.builder()
                        .refType(ApplicationConstants.WmsRefType.REQ_GI.getCode())
                        .refId(101L)
                        .quantity(new BigDecimal("5"))
                        .build()))
                .build();

        assertThrows(
                BusinessException.class,
                () -> service.createTask(context, request)
        );

        verify(invTransactionRepo, never())
                .streamAllByCompanyIdAndIdIn(any(), any());
    }

    @Test
    void rejectsMissingReferenceTypeBeforeInferringReferenceIdNamespace() {
        WmsTaskRequest request = WmsTaskRequest.builder()
                .header(WmsTaskDTO.builder()
                        .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                        .build())
                .lines(List.of(WmsTaskLineDTO.builder()
                        .refId(101L)
                        .quantity(new BigDecimal("5"))
                        .build()))
                .build();

        assertThrows(
                BusinessException.class,
                () -> service.createTask(context, request)
        );

        verify(invTransactionRepo, never())
                .streamAllByCompanyIdAndIdIn(any(), any());
    }

    @Test
    void startsRequestPickingAgainstRequestLineInsteadOfInventoryTransaction() {
        RequestPickingSource source = mockRequestPickingSource(
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
        );
        when(redisLockService.executeMultiLock(anyList(), any(), eq(0), eq(0L)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(1)).get());
        when(transitionService.startTask(context, source.task().getId()))
                .thenReturn(source.task());

        service.startRequest(context, source.task().getId());

        verify(transitionService).startTask(context, source.task().getId());
        verify(invTransactionRepo, never())
                .streamAllByCompanyIdAndIdIn(any(), any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONFIRM_ONLY", "MOVE_TO_STAGING"})
    void approvesRequestPickingOnlyWhileRequestSourceIsStillValid(String locationMode) {
        RequestPickingSource source = mockRequestPickingSource(
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
        );
        TenantWmsConfig config = enabledLogistics();
        config.setPickingLocationMode(locationMode);
        when(wmsConfigService.getWmsConfig(context)).thenReturn(config);
        if (ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode().equals(locationMode)) {
            source.line().setToLocationId(201L);
            when(mdCatalog.locationsByIds(context, Set.of(200L, 201L)))
                    .thenReturn(Stream.of(
                            WarehouseLocationDTO.builder().id(200L).code("BIN-01")
                                    .warehouseId(3L).isLeaf(true).status(ApplicationConstants.STATUS_ACTIVE).build(),
                            WarehouseLocationDTO.builder().id(201L).code("STAGING")
                                    .warehouseId(3L).isLeaf(true).status(ApplicationConstants.STATUS_ACTIVE).build()).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        }
        WmsTask approved = WmsTask.builder()
                .id(source.task().getId())
                .companyId(1L)
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode())
                .build();
        when(redisLockService.executeMultiLock(anyList(), any(), eq(0), eq(0L)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(1)).get());
        when(transitionService.approve(context, source.task().getId()))
                .thenReturn(approved);
        when(taskRepo.findFirstByCompanyIdAndId(1L, source.task().getId()))
                .thenReturn(Optional.of(source.task()), Optional.of(approved));

        WmsTask result = service.approveTask(context, source.task().getId());

        assertEquals(ApplicationConstants.STATUS_APPROVED, result.getStatus());
        verify(transitionService).approve(context, source.task().getId());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WmsTaskExecutionDTO>> executionCaptor = ArgumentCaptor.forClass(List.class);
        verify(taskExecutionService).execute(eq(context), eq(source.task().getId()), executionCaptor.capture());
        assertEquals("LOT-01", executionCaptor.getValue().getFirst().getActualLotCode());
        assertEquals("BIN-01", executionCaptor.getValue().getFirst().getActualLocationCode());
        assertEquals(source.line().getToLocationId() == null ? null : "STAGING",
                executionCaptor.getValue().getFirst().getToLocationCode());
        verify(invTransactionRepo, never())
                .streamAllByCompanyIdAndIdIn(any(), any());
    }

    @ParameterizedTest
    @CsvSource({
            "submit,missing", "approve,missing",
            "submit,unknown", "approve,unknown",
            "submit,inactive", "approve,inactive",
            "submit,expired", "approve,expired",
            "submit,invalid-source", "approve,invalid-source",
            "submit,item", "approve,item",
            "submit,site", "approve,site",
            "submit,warehouse", "approve,warehouse",
            "submit,missing-location", "approve,missing-location",
            "submit,unknown-location", "approve,unknown-location"
    })
    void rejectsInvalidPickingPlanBeforeWorkflowChanges(String phase, String defect) {
        RequestPickingSource source = mockRequestPickingSource(
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode());
        LotMaster lot = pickingLot();
        lot.setStatus(ApplicationConstants.STATUS_ACTIVE);
        switch (defect) {
            case "missing" -> source.line().setLotId(null);
            case "unknown" -> lot.setId(8L);
            case "inactive" -> lot.setStatus(ApplicationConstants.STATUS_INACTIVE);
            case "expired" -> lot.setExpiredDate(Instant.EPOCH);
            case "invalid-source" -> source.line().setStockSource("INVALID");
            case "item" -> lot.setItemId(99L);
            case "site" -> lot.setSiteId(99L);
            case "warehouse" -> lot.setWarehouseId(99L);
            case "missing-location" -> source.line().setFromLocationId(null);
            case "unknown-location" -> source.line().setFromLocationId(999L);
            default -> throw new IllegalArgumentException(defect);
        }
        lenient().when(lotMasterRepo.findAllByCompanyIdAndIdIn(1L, Set.of(7L)))
                .thenReturn("unknown".equals(defect) ? List.of() : List.of(lot));
        lenient().when(transitionService.approve(context, 20L)).thenReturn(source.task());
        lenient().when(transitionService.startTask(context, 20L)).thenReturn(source.task());

        BusinessException error = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service,
                "submit".equals(phase) ? "startRequestLocked" : "approveAndAutoExecutePlannedTask",
                context, 20L));

        assertEquals(switch (defect) {
            case "missing", "unknown", "inactive" -> "7102";
            case "expired" -> ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity.getCode();
            case "invalid-source" -> ApplicationConstants.ValidationCode.invalid_request.getCode();
            case "missing-location" -> "11315";
            case "unknown-location" -> ApplicationConstants.ValidationCode.warehouse_location_validate_not_found.getCode();
            default -> "11328";
        }, error.getCode());
        verifyNoInteractions(transitionService, taskExecutionService, locationMovementService);
    }

    @ParameterizedTest
    @CsvSource({
            "submit,missing-target", "approve,missing-target",
            "submit,unknown-target", "approve,unknown-target",
            "submit,inactive-source", "approve,inactive-source",
            "submit,inactive-target", "approve,inactive-target",
            "submit,non-leaf-target", "approve,non-leaf-target",
            "submit,wrong-warehouse", "approve,wrong-warehouse",
            "submit,same-location", "approve,same-location"
    })
    void stagingPlanMustBeReadyBeforeWorkflowTransition(String phase, String defect) {
        RequestPickingSource source = mockRequestPickingSource(
                ApplicationConstants.STATUS_APPROVED, ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode());
        TenantWmsConfig config = enabledLogistics();
        config.setPickingLocationMode(ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode());
        when(wmsConfigService.getWmsConfig(context)).thenReturn(config);
        WarehouseLocationDTO from = WarehouseLocationDTO.builder().id(200L).code("BIN-01")
                .warehouseId(3L).isLeaf(true).status(ApplicationConstants.STATUS_ACTIVE).build();
        WarehouseLocationDTO target = WarehouseLocationDTO.builder().id(201L).code("STAGING")
                .warehouseId(3L).isLeaf(true).status(ApplicationConstants.STATUS_ACTIVE).build();
        source.line().setToLocationId(201L);
        switch (defect) {
            case "missing-target" -> source.line().setToLocationId(null);
            case "unknown-target" -> target.setId(999L);
            case "inactive-source" -> from.setStatus(ApplicationConstants.STATUS_INACTIVE);
            case "inactive-target" -> target.setStatus(ApplicationConstants.STATUS_INACTIVE);
            case "non-leaf-target" -> target.setIsLeaf(false);
            case "wrong-warehouse" -> target.setWarehouseId(99L);
            case "same-location" -> source.line().setToLocationId(200L);
            default -> throw new IllegalArgumentException(defect);
        }
        lenient().when(mdCatalog.locationsByIds(eq(context), any()))
                .thenReturn(Stream.of(from, target).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        lenient().when(transitionService.startTask(context, 20L)).thenReturn(source.task());
        lenient().when(transitionService.approve(context, 20L)).thenReturn(source.task());

        BusinessException error = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "submit".equals(phase) ? "startRequestLocked" : "approveAndAutoExecutePlannedTask",
                context, 20L));

        assertEquals((switch (defect) {
            case "missing-target" -> ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_to_location_id;
            case "unknown-target", "inactive-source", "inactive-target" ->
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_found;
            case "non-leaf-target" -> ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf;
            case "wrong-warehouse" -> ApplicationConstants.ValidationCode.warehouse_location_validate_not_belong_warehouse;
            default -> ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_location_id;
        }).getCode(), error.getCode());
        verifyNoInteractions(transitionService, taskExecutionService, locationMovementService);
    }

    @Test
    void savingStagingPickingWithoutTargetFailsBeforeLinesAndFulfillmentAreSaved() {
        mockGenericPickingSave();
        TenantWmsConfig config = enabledLogistics();
        config.setPickingLocationMode(ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode());
        when(wmsConfigService.getWmsConfig(context)).thenReturn(config);
        WmsTaskLineDTO line = genericPickingLine();
        line.setLotId(7L);

        BusinessException error = assertThrows(BusinessException.class, () -> service.createTask(context,
                WmsTaskRequest.builder().header(WmsTaskDTO.builder().taskType("PICKING").build())
                        .lines(List.of(line)).build()));

        assertEquals(ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_to_location_id.getCode(),
                error.getCode());
        verify(taskLineRepo, never()).saveAll(any());
        verifyNoInteractions(pickingFulfillmentService, transitionService, taskExecutionService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "unknown-code", "unknown-id", "mismatched-code-id"})
    void rejectsPickingSaveWithoutResolvedLot(String defect) {
        WmsTaskLineDTO line = genericPickingLine();
        switch (defect) {
            case "unknown-code" -> line.setLotCode("UNKNOWN");
            case "unknown-id" -> line.setLotId(999L);
            case "mismatched-code-id" -> {
                line.setLotCode("LOT-01");
                line.setLotId(999L);
            }
            default -> { }
        }
        mockGenericPickingSave();

        BusinessException error = assertThrows(BusinessException.class, () -> service.createTask(
                context, WmsTaskRequest.builder()
                        .header(WmsTaskDTO.builder().taskType("PICKING").build())
                        .lines(List.of(line)).build()));

        assertEquals("mismatched-code-id".equals(defect) ? "11328" : "7102", error.getCode());
        verify(taskLineRepo, never()).saveAll(any());
        verifyNoInteractions(pickingFulfillmentService);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void pickingSaveResolvesLotIdEvenWhenItemLotManagementChanges(boolean lotManaged) {
        WmsTaskLineDTO line = genericPickingLine();
        line.setLotId(7L);
        mockGenericPickingSave();
        when(mdCatalog.itemsByCodes(context, Set.of("ITEM-01"))).thenReturn(Map.of(
                "ITEM-01", ItemDTO.builder().id(6L).code("ITEM-01").status(1)
                        .lotManaged(lotManaged).useManualLot(lotManaged).build()));

        service.createTask(context, WmsTaskRequest.builder()
                .header(WmsTaskDTO.builder().taskType("PICKING").build())
                .lines(List.of(line)).build());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WmsTaskLine>> saved = ArgumentCaptor.forClass(List.class);
        verify(taskLineRepo).saveAll(saved.capture());
        assertEquals(7L, saved.getValue().getFirst().getLotId());
    }

    @Test
    void pickingUpdateResolvesLotIdWithoutRequiringLotCode() {
        mockGenericPickingSave();
        WmsTask task = WmsTask.builder().id(20L).companyId(1L).code("TSK-PICKING-20").taskType("PICKING")
                .status(ApplicationConstants.STATUS_NEW).state("NEW").build();
        WmsTaskLine existing = WmsTaskLine.builder().id(30L).taskId(20L).companyId(1L)
                .itemId(6L).siteId(2L).warehouseId(3L).fromLocationId(200L)
                .refType("REQ-GI").refId(101L)
                .quantity(BigDecimal.ONE).unit("EA").state("NEW").build();
        when(taskRepo.findFirstByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(task));
        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L)).thenReturn(List.of(existing));
        WmsTaskLineDTO patch = WmsTaskLineDTO.builder().id(30L).lotId(7L).build();

        service.updateTask(context, 20L, WmsTaskRequest.builder()
                .header(WmsTaskDTO.builder().build()).lines(List.of(patch)).build());

        assertEquals(7L, existing.getLotId());
        verify(taskLineRepo).saveAll(List.of(existing));
    }

    @Test
    void pickingHeaderUpdateCannotKeepLegacyLineWithoutLot() {
        WmsTask task = WmsTask.builder().id(20L).companyId(1L).code("TSK-PICKING-20").taskType("PICKING")
                .status(ApplicationConstants.STATUS_NEW).state("NEW").build();
        WmsTaskLine existing = WmsTaskLine.builder().id(30L).itemId(6L)
                .fromLocationId(200L).quantity(BigDecimal.ONE).state("NEW").build();
        when(taskRepo.findFirstByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(task));
        when(taskRepo.save(task)).thenReturn(task);
        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L)).thenReturn(List.of(existing));

        BusinessException error = assertThrows(BusinessException.class, () -> service.updateTask(
                context, 20L, WmsTaskRequest.builder().header(WmsTaskDTO.builder().build()).build()));

        assertEquals("7102", error.getCode());
        verify(taskLineRepo, never()).saveAll(any());
        verifyNoInteractions(pickingFulfillmentService);
    }

    private WmsTaskLineDTO genericPickingLine() {
        return WmsTaskLineDTO.builder().itemCode("ITEM-01").warehouseCode("WH-01")
                .fromLocationId(200L).refType("REQ-GI").refId(101L)
                .quantity(new BigDecimal("5")).unit("EA").build();
    }

    @Test
    void taskCodeIsNormalizedBeforeLockingAndReturnedAsSaved() {
        mockGenericPickingSave();
        WmsTaskLineDTO line = genericPickingLine();
        line.setLotId(7L);
        WmsTaskDTO header = WmsTaskDTO.builder().code(" picking-01_a.b ").taskType("PICKING").build();

        service.createTask(context, WmsTaskRequest.builder().header(header).lines(List.of(line)).build());

        assertEquals("PICKING-01_A.B", header.getCode());
        ArgumentCaptor<WmsTask> task = ArgumentCaptor.forClass(WmsTask.class);
        verify(taskRepo).save(task.capture());
        assertEquals(header.getCode(), task.getValue().getCode());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> locks = ArgumentCaptor.forClass(List.class);
        verify(redisLockService).executeMultiLock(locks.capture(), any(), eq(0), eq(0L));
        assertTrue(locks.getValue().contains(RedisLockService.LockKeyBuilder.wmsTaskCode(1L, header.getCode())));
    }

    @Test
    void duplicateTaskCodeIsRejectedBeforeSavingOrSynchronizing() {
        when(taskRepo.existsByCompanyIdAndCodeIgnoreCase(1L, "PICKING-01")).thenReturn(true);

        BusinessException error = assertThrows(BusinessException.class, () -> service.createTask(context,
                WmsTaskRequest.builder().header(WmsTaskDTO.builder().code("picking-01").taskType("PICKING").build())
                        .lines(List.of(genericPickingLine())).build()));

        assertEquals(ApplicationConstants.ValidationCode.exists_code.getCode(), error.getCode());
        verify(taskRepo, never()).save(any());
        verify(taskLineRepo, never()).saveAll(any());
        verifyNoInteractions(pickingFulfillmentService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ITEM_LOCATION", "OFFICIAL_STOCK"})
    void creatingPickingWithoutSourceLocationFailsBeforeSavingLines(String stockSource) {
        mockGenericPickingSave();
        WmsTaskLineDTO line = genericPickingLine();
        line.setLotId(7L);
        line.setStockSource(stockSource);
        line.setFromLocationId(null);

        BusinessException error = assertThrows(BusinessException.class, () -> service.createTask(context,
                WmsTaskRequest.builder().header(WmsTaskDTO.builder().taskType("PICKING").build())
                        .lines(List.of(line)).build()));

        assertEquals(ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_from_location_id.getCode(),
                error.getCode());
        verify(taskLineRepo, never()).saveAll(any());
        verifyNoInteractions(pickingFulfillmentService);
    }

    @Test
    void manuallySelectedOfficialSourceRequiresLocationWhenGeneratingPicking() {
        WmsPickingPlanLineRequest selection = new WmsPickingPlanLineRequest();
        selection.setRequestLineId(101L);
        selection.setLotId(7L);
        selection.setStockSource(PickingStockSource.OFFICIAL_STOCK);
        selection.setQuantity(BigDecimal.ONE);

        BusinessException error = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                requestPickingPlanningService, "validatePickingSelection", selection));

        assertEquals(ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_from_location_id.getCode(),
                error.getCode());
    }

    @ParameterizedTest
    @ValueSource(strings = {"submit", "approve"})
    void officialPickingRequiresSourceLocationBeforeWorkflowChanges(String phase) {
        RequestPickingSource source = mockRequestPickingSource(
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode());
        source.line().setStockSource(PickingStockSource.OFFICIAL_STOCK);
        source.line().setFromLocationId(null);
        source.line().setInventoryLocationId(null);
        LotMaster lot = pickingLot();
        lot.setLocationId(null);
        lot.setStatus(ApplicationConstants.STATUS_ACTIVE);
        lenient().when(lotMasterRepo.findAllByCompanyIdAndIdIn(1L, Set.of(7L)))
                .thenReturn(List.of(lot));

        BusinessException error = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "submit".equals(phase) ? "startRequestLocked" : "approveAndAutoExecutePlannedTask",
                context, source.task().getId()));

        assertEquals(ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_from_location_id.getCode(),
                error.getCode());
        verifyNoInteractions(transitionService, taskExecutionService, locationMovementService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"ITEM_LOCATION", "OFFICIAL_STOCK"})
    void rejectsUnavailablePickingSourceWhenCreatingTask(String source) {
        Long officialLocation = PickingStockSource.isOfficial(source) ? 200L : null;
        mockGenericPickingSave(officialLocation);
        WmsTaskLineDTO line = genericPickingLine();
        line.setLotId(7L);
        line.setStockSource(source);
        if (PickingStockSource.isOfficial(source)) {
            line.setInventoryLocationId(200L);
            line.setRequestAllocationId(500L);
            line.setInventoryStockId(600L);
        }
        mockPickingPlanStock(new BigDecimal("2"), List.of(), officialLocation);

        BusinessException error = assertThrows(BusinessException.class, () -> service.createTask(
                context, WmsTaskRequest.builder()
                        .header(WmsTaskDTO.builder().taskType("PICKING").build())
                        .lines(List.of(line)).build()));

        assertEquals(pickingShortageCode(source), error.getCode());
        verify(taskLineRepo, never()).saveAll(any());
        verifyNoInteractions(pickingFulfillmentService);
    }

    @Test
    void rejectsMissingPhysicalStockOnHeaderOnlyPickingUpdate() {
        mockGenericPickingSave();
        WmsTask task = WmsTask.builder().id(20L).companyId(1L).code("TSK-PICKING-20").taskType("PICKING")
                .status(ApplicationConstants.STATUS_NEW).state("NEW").build();
        WmsTaskLine line = WmsTaskLine.builder().id(30L).taskId(20L).companyId(1L)
                .itemId(6L).siteId(2L).warehouseId(3L).lotId(7L).fromLocationId(200L)
                .quantity(BigDecimal.ONE).unit("EA").state("NEW").build();
        when(taskRepo.findFirstByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(task));
        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L)).thenReturn(List.of(line));
        mockPickingPlanStock(new BigDecimal("20"), List.of());

        BusinessException error = assertThrows(BusinessException.class, () -> service.updateTask(
                context, 20L, WmsTaskRequest.builder().header(WmsTaskDTO.builder().build()).build()));

        assertEquals(pickingShortageCode(PickingStockSource.ITEM_LOCATION), error.getCode());
        verify(taskLineRepo, never()).saveAll(any());
    }

    @ParameterizedTest
    @CsvSource({"submit,ITEM_LOCATION", "approve,ITEM_LOCATION",
            "submit,OFFICIAL_STOCK", "approve,OFFICIAL_STOCK"})
    void rejectsPickingStockShortageBeforeWorkflowTransition(String phase, String stockSource) {
        RequestPickingSource source = mockRequestPickingSource(
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode(),
                PickingStockSource.isOfficial(stockSource) ? 200L : null);
        source.line().setStockSource(stockSource);
        mockPickingPlanStock(new BigDecimal("2"), List.of(),
                PickingStockSource.isOfficial(stockSource) ? 200L : null);
        lenient().when(transitionService.startTask(context, 20L)).thenReturn(source.task());
        lenient().when(transitionService.approve(context, 20L)).thenReturn(source.task());

        BusinessException error = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "submit".equals(phase) ? "startRequestLocked" : "approveAndAutoExecutePlannedTask",
                context, 20L));

        assertEquals(pickingShortageCode(stockSource), error.getCode());
        verifyNoInteractions(transitionService, taskExecutionService, locationMovementService);
    }

    private String pickingShortageCode(String source) {
        return (PickingStockSource.isOfficial(source)
                ? ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity
                : ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand).getCode();
    }

    @ParameterizedTest
    @ValueSource(strings = {"executed", "cancelled", "completed"})
    void pickingCreateCannotBypassStockValidationByFakingProgress(String defect) {
        mockGenericPickingSave();
        WmsTaskLineDTO line = genericPickingLine();
        line.setLotId(7L);
        if ("executed".equals(defect)) {
            line.setExecutedQuantity(line.getQuantity());
        } else {
            line.setState("cancelled".equals(defect) ? "CANCELLED" : "COMPLETED");
        }

        BusinessException error = assertThrows(BusinessException.class, () -> service.createTask(
                context, WmsTaskRequest.builder().header(WmsTaskDTO.builder().taskType("PICKING").build())
                        .lines(List.of(line)).build()));

        assertEquals(("executed".equals(defect)
                ? ApplicationConstants.ValidationCode.wms_task_line_validate_invalid_quantity
                : ApplicationConstants.ValidationCode.wms_task_validate_invalid_state).getCode(), error.getCode());
        verify(taskLineRepo, never()).saveAll(any());
        verifyNoInteractions(pickingFulfillmentService);
    }

    @Test
    void savesOfficialStockSourceFromJsonAndLocksTheStockPool() throws Exception {
        mockGenericPickingSave(200L);
        mockPickingPlanStock(new BigDecimal("25"), List.of(), 200L);
        WmsTaskLineDTO line = new ObjectMapper().readValue("""
                {"itemCode":"ITEM-01","warehouseCode":"WH-01","lotId":7,"stockSource":"OFFICIAL_STOCK",
                 "refType":"REQ-GI","refId":101,"requestHeaderId":10,"quantity":1,"unit":"KG",
                 "fromLocationId":200,"inventoryLocationId":200}
                """, WmsTaskLineDTO.class);

        service.createTask(context, WmsTaskRequest.builder()
                .header(WmsTaskDTO.builder().taskType("PICKING").build()).lines(List.of(line)).build());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WmsTaskLine>> saved = ArgumentCaptor.forClass(List.class);
        verify(taskLineRepo).saveAll(saved.capture());
        assertEquals(PickingStockSource.OFFICIAL_STOCK, saved.getValue().getFirst().getStockSource());
        assertEquals(200L, saved.getValue().getFirst().getFromLocationId());
        assertEquals(500L, saved.getValue().getFirst().getRequestAllocationId());
        assertEquals(600L, saved.getValue().getFirst().getInventoryStockId());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> locks = ArgumentCaptor.forClass(List.class);
        verify(redisLockService).executeMultiLock(locks.capture(), any(), eq(0), eq(0L));
        assertTrue(locks.getValue().contains(RedisLockService.LockKeyBuilder.wmsPickingPool(1L, 2L, 3L, 6L)));
        assertTrue(locks.getValue().contains(RedisLockService.LockKeyBuilder.itemWarehouse(1L, 6L, 2L, 3L, 200L)));
        assertTrue(locks.getValue().contains(RedisLockService.LockKeyBuilder.wmsRequest(1L, 10L)));
    }

    @ParameterizedTest
    @CsvSource({
            "create,empty,false,true", "create,spaces,false,true",
            "create,empty,true,false", "create,spaces,true,false",
            "update,empty,false,true", "update,spaces,false,true",
            "update,empty,true,false", "update,spaces,true,false"
    })
    void savesOfficialPickingWithBlankOptionalLocationCodes(
            String phase,
            String blankKind,
            boolean hasTargetId,
            boolean hasSourceCode
    ) {
        mockGenericPickingSave(200L);
        mockPickingPlanStock(new BigDecimal("25"), List.of(), 200L);
        String blankCode = "empty".equals(blankKind) ? "" : " \t ";
        WmsTaskLineDTO line = genericPickingLine();
        line.setQuantity(BigDecimal.ONE);
        line.setLotId(7L);
        line.setStockSource(PickingStockSource.OFFICIAL_STOCK);
        line.setInventoryLocationId(200L);
        line.setFromLocationCode(hasSourceCode ? "BIN-01" : blankCode);
        line.setToLocationCode(blankCode);
        if (hasSourceCode) {
            when(mdCatalog.physicalLocationsByCodes(context, Set.of("BIN-01")))
                    .thenAnswer(ignored -> Stream.of(WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE).id(200L)
                            .code("BIN-01").warehouseId(3L).isLeaf(true).build()).collect(Collectors.toMap(WarehouseLocationDTO::getCode, Function.identity(), (first, second) -> first)));
        }
        WmsTaskRequest request = WmsTaskRequest.builder()
                .header(WmsTaskDTO.builder().taskType("PICKING").build())
                .lines(List.of(line))
                .build();

        if ("create".equals(phase)) {
            line.setToLocationId(hasTargetId ? 200L : null);
            service.createTask(context, request);
        } else {
            WmsTask task = WmsTask.builder().id(20L).companyId(1L).code("TSK-PICKING-20")
                    .taskType("PICKING").status(ApplicationConstants.STATUS_NEW).state("NEW").build();
            WmsTaskLine existing = WmsTaskLine.builder().id(30L).taskId(20L).companyId(1L)
                    .itemId(6L).siteId(2L).warehouseId(3L).lotId(7L).fromLocationId(200L)
                    .toLocationId(hasTargetId ? 200L : null).inventoryLocationId(200L)
                    .stockSource(PickingStockSource.OFFICIAL_STOCK).refType("REQ-GI").refId(101L)
                    .quantity(BigDecimal.ONE).unit("EA").state("NEW").build();
            when(taskRepo.findFirstByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(task));
            when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L)).thenReturn(List.of(existing));
            line.setId(30L);
            service.updateTask(context, 20L, request);
        }

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WmsTaskLine>> saved = ArgumentCaptor.forClass(List.class);
        verify(taskLineRepo).saveAll(saved.capture());
        WmsTaskLine stored = saved.getValue().getFirst();
        assertEquals(PickingStockSource.OFFICIAL_STOCK, stored.getStockSource());
        assertEquals(200L, stored.getFromLocationId());
        assertEquals(hasTargetId ? 200L : null, stored.getToLocationId());
        verifyNoInteractions(taskExecutionService, locationMovementService);
    }

    @ParameterizedTest
    @CsvSource({
            "create,OFFICIAL_STOCK", "append,OFFICIAL_STOCK",
            "create,ITEM_LOCATION", "append,ITEM_LOCATION"
    })
    void infersStockSourceWhenSavingNewPickingLineWithoutMarker(String phase, String expectedSource) {
        mockGenericPickingSave(200L);
        mockPickingPlanStock(new BigDecimal("25"), PickingStockSource.isOfficial(expectedSource)
                ? List.of() : List.of(physicalStock(200L, 7L, new BigDecimal("20"))), 200L);
        WmsTaskLineDTO line = genericPickingLine();
        line.setQuantity(BigDecimal.ONE);
        line.setLotId(7L);
        line.setInventoryLocationId(200L);
        line.setToLocationCode("");
        WmsTaskRequest request = WmsTaskRequest.builder()
                .header(WmsTaskDTO.builder().taskType("PICKING").build())
                .lines(List.of(line))
                .build();

        if ("create".equals(phase)) {
            service.createTask(context, request);
        } else {
            WmsTask task = WmsTask.builder().id(20L).companyId(1L).code("TSK-PICKING-20")
                    .taskType("PICKING").status(ApplicationConstants.STATUS_NEW).state("NEW").build();
            when(taskRepo.findFirstByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(task));
            when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L)).thenReturn(List.of());
            service.updateTask(context, 20L, request);
        }

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WmsTaskLine>> saved = ArgumentCaptor.forClass(List.class);
        verify(taskLineRepo).saveAll(saved.capture());
        WmsTaskLine stored = saved.getValue().getFirst();
        assertEquals(expectedSource, stored.getStockSource());
        assertEquals(7L, stored.getLotId());
        assertEquals(200L, stored.getFromLocationId());
        assertNull(stored.getToLocationId());
        assertEquals(10L, stored.getRequestHeaderId());
        assertEquals(500L, stored.getRequestAllocationId());
        verifyNoInteractions(taskExecutionService, locationMovementService);
    }

    @Test
    void officialStockDoesNotReplaceExplicitPhysicalStockSource() {
        mockGenericPickingSave(200L);
        mockPickingPlanStock(new BigDecimal("25"), List.of(), 200L);
        WmsTaskLineDTO line = genericPickingLine();
        line.setQuantity(BigDecimal.ONE);
        line.setLotId(7L);
        line.setInventoryLocationId(200L);
        line.setStockSource(PickingStockSource.ITEM_LOCATION);

        BusinessException error = assertThrows(BusinessException.class, () -> service.createTask(context,
                WmsTaskRequest.builder().header(WmsTaskDTO.builder().taskType("PICKING").build())
                        .lines(List.of(line)).build()));

        assertEquals(ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand.getCode(),
                error.getCode());
        verify(taskLineRepo, never()).saveAll(any());
        verifyNoInteractions(pickingFulfillmentService, taskExecutionService, locationMovementService);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void updatingLegacyPickingDoesNotInferSource(boolean headerOnly) {
        mockGenericPickingSave(200L);
        mockPickingPlanStock(new BigDecimal("25"), List.of(), 200L);
        WmsTask task = WmsTask.builder().id(20L).companyId(1L).code("TSK-PICKING-20")
                .taskType("PICKING").status(ApplicationConstants.STATUS_NEW).state("NEW").build();
        WmsTaskLine existing = WmsTaskLine.builder().id(30L).taskId(20L).companyId(1L)
                .itemId(6L).siteId(2L).warehouseId(3L).lotId(7L).fromLocationId(200L)
                .inventoryLocationId(200L).refType("REQ-GI").refId(101L)
                .quantity(BigDecimal.ONE).unit("EA").state("NEW").build();
        when(taskRepo.findFirstByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(task));
        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L)).thenReturn(List.of(existing));
        WmsTaskLineDTO line = genericPickingLine();
        line.setId(30L);
        line.setQuantity(BigDecimal.ONE);
        WmsTaskRequest request = WmsTaskRequest.builder().header(WmsTaskDTO.builder().build())
                .lines(headerOnly ? null : List.of(line)).build();

        BusinessException error = assertThrows(BusinessException.class,
                () -> service.updateTask(context, 20L, request));

        assertEquals(ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand.getCode(),
                error.getCode());
        assertNull(existing.getStockSource());
        verify(taskLineRepo, never()).saveAll(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown-code", "unknown-id", "mismatched-code-id"})
    void blankLocationHandlingStillRejectsUnknownOrMismatchedTargetLocations(String defect) {
        mockGenericPickingSave(200L);
        WmsTaskLineDTO line = genericPickingLine();
        line.setLotId(7L);
        line.setToLocationCode("unknown-code".equals(defect) ? "UNKNOWN"
                : "unknown-id".equals(defect) ? "" : "BIN-01");
        if (!"unknown-code".equals(defect)) {
            line.setToLocationId(999L);
            when(mdCatalog.locationsByIds(context, Set.of(200L, 999L)))
                    .thenAnswer(ignored -> Stream.of(WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE).id(200L)
                            .code("BIN-01").warehouseId(3L).isLeaf(true).build()).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        }
        if ("mismatched-code-id".equals(defect)) {
            when(mdCatalog.physicalLocationsByCodes(context, Set.of("BIN-01")))
                    .thenAnswer(ignored -> Stream.of(WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE).id(200L)
                            .code("BIN-01").warehouseId(3L).isLeaf(true).build()).collect(Collectors.toMap(WarehouseLocationDTO::getCode, Function.identity(), (first, second) -> first)));
        }

        BusinessException error = assertThrows(BusinessException.class, () -> service.createTask(context,
                WmsTaskRequest.builder().header(WmsTaskDTO.builder().taskType("PICKING").build())
                        .lines(List.of(line)).build()));

        assertEquals(("mismatched-code-id".equals(defect)
                ? ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_location_id
                : ApplicationConstants.ValidationCode.warehouse_location_validate_not_found).getCode(),
                error.getCode());
        verify(taskRepo, never()).save(any());
        verify(taskLineRepo, never()).saveAll(any());
    }

    @Test
    void rejectsCancelledRequestAlreadyWhenSavingPicking() {
        mockGenericPickingSave();
        WmsTaskLineDTO line = genericPickingLine();
        line.setLotId(7L);
        when(requestHeaderRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(10L)))
                .thenAnswer(ignored -> Stream.of(WmsRequestHeader.builder().id(10L).type("REQ-GI")
                        .status(ApplicationConstants.STATUS_CANCELLED).state("CANCELLED").build()));

        BusinessException error = assertThrows(BusinessException.class, () -> service.createTask(
                context, WmsTaskRequest.builder().header(WmsTaskDTO.builder().taskType("PICKING").build())
                        .lines(List.of(line)).build()));

        assertEquals(ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status.getCode(),
                error.getCode());
        verifyNoInteractions(transitionService, taskExecutionService, locationMovementService);
    }

    @Test
    void approvesOfficialPickingWithSourceLocationAndPassesActualLotToExecution() {
        RequestPickingSource source = mockRequestPickingSource(
                ApplicationConstants.STATUS_APPROVED, ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode(), 200L);
        source.line().setStockSource(PickingStockSource.OFFICIAL_STOCK);
        mockPickingPlanStock(new BigDecimal("25"), List.of(), 200L);
        WmsTask approved = WmsTask.builder().id(20L).companyId(1L).code("TSK-PICKING-20").taskType("PICKING")
                .status(ApplicationConstants.STATUS_APPROVED).state("IN_PROGRESS").build();
        when(transitionService.approve(context, 20L)).thenReturn(approved);

        service.approveTask(context, 20L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WmsTaskExecutionDTO>> executions = ArgumentCaptor.forClass(List.class);
        verify(taskExecutionService).execute(eq(context), eq(20L), executions.capture());
        assertEquals("LOT-01", executions.getValue().getFirst().getActualLotCode());
        assertEquals("BIN-01", executions.getValue().getFirst().getActualLocationCode());
        assertEquals(new BigDecimal("5"), executions.getValue().getFirst().getActualQuantity());
    }

    @Test
    void partialUpdateChecksNewLineAndSynchronizesItTogetherWithRetainedLines() {
        mockGenericPickingSave();
        WmsTask task = WmsTask.builder().id(20L).companyId(1L).code("TSK-PICKING-20").taskType("PICKING")
                .status(ApplicationConstants.STATUS_NEW).state("NEW").build();
        WmsTaskLine existing = WmsTaskLine.builder().id(30L).taskId(20L).companyId(1L)
                .itemId(6L).siteId(2L).warehouseId(3L).lotId(7L).fromLocationId(200L)
                .refType("REQ-GI").refId(101L).quantity(new BigDecimal("16")).unit("EA").state("NEW").build();
        when(taskRepo.findFirstByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(task));
        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L)).thenReturn(List.of(existing));
        WmsTaskLineDTO additional = genericPickingLine();
        additional.setLotId(7L);

        assertThrows(BusinessException.class, () -> service.updateTask(context, 20L,
                WmsTaskRequest.builder().header(WmsTaskDTO.builder().build()).lines(List.of(additional)).build()));
        verify(taskLineRepo, never()).saveAll(any());

        existing.setQuantity(new BigDecimal("15"));
        service.updateTask(context, 20L, WmsTaskRequest.builder().header(WmsTaskDTO.builder().build())
                .lines(List.of(additional)).build());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WmsTaskLine>> effectiveLines = ArgumentCaptor.forClass(List.class);
        verify(pickingFulfillmentService).synchronize(eq(context), eq(task), effectiveLines.capture());
        assertEquals(2, effectiveLines.getValue().size());
        assertTrue(effectiveLines.getValue().contains(existing));
    }

    private void mockPickingPlanStock(BigDecimal lotAvailable, List<ItemLocation> physical) {
        mockPickingPlanStock(lotAvailable, physical, null);
    }

    private void mockPickingPlanStock(BigDecimal lotAvailable, List<ItemLocation> physical, Long officialLocation) {
        LotMaster lot = pickingLot();
        lot.setLocationId(officialLocation);
        lot.setStatus(ApplicationConstants.STATUS_ACTIVE);
        lot.setAvailable(lotAvailable);
        lenient().when(lotMasterRepo.streamPickingLots(1L, Set.of(2L), Set.of(3L), Set.of(6L)))
                .thenAnswer(ignored -> Stream.of(lot));
        lenient().when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                1L, Set.of(2L), Set.of(3L), Set.of(6L)))
                .thenAnswer(ignored -> physical.stream());
        lenient().when(mdCatalog.locationsByIds(context, Set.of(200L)))
                .thenAnswer(ignored -> Stream.of(WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE).id(200L).code("BIN-01")
                        .warehouseId(3L).isLeaf(true).build()).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
    }

    private void mockGenericPickingSave() {
        mockGenericPickingSave(null);
    }

    private void mockGenericPickingSave(Long officialLocation) {
        mockPickingPlanStock(new BigDecimal("20"),
                List.of(physicalStock(200L, 7L, new BigDecimal("20"))), officialLocation);
        WarehouseDTO warehouse = WarehouseDTO.builder().id(3L).siteId(2L).code("WH-01").build();
        WarehouseLocationDTO location = WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE).id(200L).code("BIN-01")
                .warehouseId(3L).isLeaf(true).build();
        LotMaster lot = pickingLot();
        lot.setLocationId(officialLocation);
        lot.setStatus(ApplicationConstants.STATUS_ACTIVE);
        lenient().when(mdCatalog.itemsByCodes(context, Set.of("ITEM-01"))).thenReturn(Map.of(
                "ITEM-01", ItemDTO.builder().id(6L).code("ITEM-01").status(1).build()));
        lenient().when(mdCatalog.warehousesByCodes(context, Set.of("WH-01")))
                .thenAnswer(ignored -> Stream.of(warehouse).collect(Collectors.toMap(WarehouseDTO::getCode, Function.identity(), (first, second) -> first)));
        lenient().when(mdCatalog.warehousesByIds(context, Set.of(3L)))
                .thenAnswer(ignored -> Stream.of(warehouse).collect(Collectors.toMap(WarehouseDTO::getId, Function.identity(), (first, second) -> first)));
        lenient().when(mdCatalog.sitesByIds(context, Set.of(2L)))
                .thenAnswer(ignored -> Stream.of(SiteDTO.builder().id(2L).isLocation(true).build()).collect(Collectors.toMap(SiteDTO::getId, Function.identity(), (first, second) -> first)));
        lenient().when(mdCatalog.warehousesByIds(context, Set.of(3L)))
                .thenReturn(Stream.of(warehouse).collect(Collectors.toMap(WarehouseDTO::getId, Function.identity(), (first, second) -> first)));
        lenient().when(mdCatalog.locationsByIds(context, Set.of(200L)))
                .thenAnswer(ignored -> Stream.of(location).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        lenient().when(mdCatalog.locationsByIds(context, Set.of(200L)))
                .thenReturn(Stream.of(location).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        lenient().when(lotMasterRepo.findByCompanyIdAndCodeIn(1L, Set.of("LOT-01")))
                .thenAnswer(ignored -> Stream.of(lot));
        lenient().when(lotMasterRepo.findAllByCompanyIdAndIdIn(1L, Set.of(7L)))
                .thenReturn(List.of(lot));
        lenient().when(taskRepo.save(any(WmsTask.class))).thenAnswer(invocation -> {
            WmsTask task = invocation.getArgument(0);
            task.setId(20L);
            return task;
        });
        lenient().when(taskLineRepo.saveAll(anyList())).thenAnswer(invocation -> {
            List<WmsTaskLine> lines = invocation.getArgument(0);
            for (int index = 0; index < lines.size(); index++) {
                WmsTaskLine line = lines.get(index);
                if (line.getId() == null) {
                    line.setId(100L + index);
                }
            }
            return lines;
        });
        lenient().when(requestLineRepo.findAllByCompanyIdAndIdIn(1L, Set.of(101L)))
                .thenReturn(List.of(WmsRequestLine.builder().id(101L).headerId(10L)
                        .itemId(6L).siteId(2L).warehouseId(3L).locationId(officialLocation).build()));
        lenient().when(requestHeaderRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(10L)))
                .thenAnswer(ignored -> Stream.of(WmsRequestHeader.builder().id(10L).code("REQ-GI-001")
                        .type("REQ-GI").status(ApplicationConstants.STATUS_APPROVED).state("IN_PROGRESS").build()));
        ItemWarehouseAllocation allocation = ItemWarehouseAllocation.builder().id(500L).headerId(10L)
                .transactionId(101L).itemWarehouseId(600L).itemId(6L).siteId(2L).warehouseId(3L)
                .locationId(officialLocation)
                .type(ApplicationConstants.AllocationType.REQ_GI.getValue())
                .state(ApplicationConstants.AllocationState.HOLD.name()).status(ApplicationConstants.STATUS_ACTIVE).build();
        lenient().when(itemWarehouseAllocationRepo.findByCompanyIdAndIdIn(1L, Set.of(500L)))
                .thenAnswer(ignored -> Stream.of(allocation));
        lenient().when(requestFulfillmentRepo.streamAllByCompanyIdAndTaskLineIdIn(eq(1L), any()))
                .thenAnswer(invocation -> {
                    Set<Long> ids = invocation.getArgument(1);
                    return ids.stream().map(lineId -> WmsRequestFulfillment.builder().taskId(20L).taskLineId(lineId)
                            .requestHeaderId(10L).requestLineId(101L).requestAllocationId(500L)
                            .documentType("PICKING").state("PICKING_PLANNED")
                            .status(ApplicationConstants.STATUS_ACTIVE).build());
                });
        lenient().doAnswer(invocation -> {
            List<WmsTaskLine> lines = invocation.getArgument(2);
            lines.forEach(line -> {
                if (line.getRequestHeaderId() == null) line.setRequestHeaderId(10L);
                if (line.getRequestAllocationId() == null) line.setRequestAllocationId(500L);
                if (line.getInventoryStockId() == null) line.setInventoryStockId(600L);
            });
            return null;
        }).when(pickingFulfillmentService).synchronize(eq(context), any(), anyList());
    }

    @Test
    void rejectsRequestPickingApprovalAfterRequestWasCancelled() {
        RequestPickingSource source = mockRequestPickingSource(
                ApplicationConstants.STATUS_CANCELLED,
                ApplicationConstants.WmsRequestState.CANCELLED.getCode()
        );
        when(redisLockService.executeMultiLock(anyList(), any(), eq(0), eq(0L)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(1)).get());

        assertThrows(
                BusinessException.class,
                () -> service.approveTask(context, source.task().getId())
        );

        verify(transitionService, never()).approve(context, source.task().getId());
    }

    @Test
    void rejectsPickingCreationWhenPhysicalStockIsNotAvailable() {
        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GI-001"))
                .thenReturn(Optional.of(goodsIssue(
                        ApplicationConstants.InventoryRequestSource.DIRECT.getCode(),
                ApplicationConstants.STATUS_APPROVED
                )));
        when(invTransactionRepo.findStockCandidatesByHeaderId(1L, 10L))
                .thenReturn(Stream.of(pickingTransaction(101L, new BigDecimal("5"), 100L)));
        when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                1L, Set.of(2L), Set.of(3L), Set.of(6L)
        )).thenReturn(Stream.empty());
        when(taskRepo.save(any(WmsTask.class))).thenAnswer(invocation -> invocation.getArgument(0));

        assertThrows(
                BusinessException.class,
                () -> service.generatePickingTask(context, "GI-001")
        );
    }

    @Test
    void acceptsCompletedPickingGateForDirectGi() {
        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GI-001"))
                .thenReturn(Optional.of(goodsIssue(
                        ApplicationConstants.InventoryRequestSource.DIRECT.getCode(),
                        ApplicationConstants.STATUS_APPROVED
                )));
        InvTransaction transaction = InvTransaction.builder()
                .id(101L)
                .companyId(1L)
                .invHeaderId(10L)
                .itemId(1L)
                .siteId(1L)
                .warehouseId(1L)
                .quantity(new BigDecimal("5"))
                .build();
        WmsPickingExecution execution = WmsPickingExecution.builder()
                .id(201L)
                .companyId(1L)
                .invHeaderId(10L)
                .invTransactionId(101L)
                .quantity(new BigDecimal("5"))
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .build();

        when(invTransactionRepo.findByCompanyIdAndInvHeaderId(1L, 10L))
                .thenReturn(Stream.of(transaction));
        when(pickingExecutionRepo.streamAllByCompanyIdAndInvHeaderIdAndStateIn(
                eq(1L), eq(10L), any())).thenReturn(Stream.of(execution));

        assertDoesNotThrow(() -> service.validatePickingCompletedForGi(context, "GI-001"));
    }

    @Test
    void rejectsGoodsIssueWhenPickingTaskIsNotCompleted() {
        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GI-001"))
                .thenReturn(Optional.of(goodsIssue(
                        ApplicationConstants.InventoryRequestSource.DIRECT.getCode(),
                        ApplicationConstants.STATUS_APPROVED
                )));
        InvTransaction transaction = InvTransaction.builder()
                .id(101L)
                .companyId(1L)
                .invHeaderId(10L)
                .quantity(new BigDecimal("5"))
                .build();
        when(invTransactionRepo.findByCompanyIdAndInvHeaderId(1L, 10L))
                .thenReturn(Stream.of(transaction));
        when(pickingExecutionRepo.streamAllByCompanyIdAndInvHeaderIdAndStateIn(
                eq(1L), eq(10L), any())).thenReturn(Stream.empty());

        assertThrows(
                BusinessException.class,
                () -> service.validatePickingCompletedForGi(context, "GI-001")
        );
    }

    @Test
    void rejectsGoodsIssueWhenManualPickingWasNeverCreated() {
        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GI-001"))
                .thenReturn(Optional.of(goodsIssue(
                        ApplicationConstants.InventoryRequestSource.DIRECT.getCode(),
                        ApplicationConstants.STATUS_APPROVED
                )));
        when(invTransactionRepo.findByCompanyIdAndInvHeaderId(1L, 10L))
                .thenReturn(Stream.of(InvTransaction.builder()
                        .id(101L)
                        .companyId(1L)
                        .invHeaderId(10L)
                        .quantity(new BigDecimal("5"))
                        .build()));
        when(pickingExecutionRepo.streamAllByCompanyIdAndInvHeaderIdAndStateIn(
                eq(1L), eq(10L), any())).thenReturn(Stream.empty());

        assertThrows(
                BusinessException.class,
                () -> service.validatePickingCompletedForGi(context, "GI-001")
        );
    }

    @Test
    void cancellingGoodsIssuePutsBackStockAndCancelsPickingTask() {
        WmsTask completed = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .code("TSK-PICK-GI-001")
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .state(ApplicationConstants.WmsTaskState.COMPLETED.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();
        WmsTaskLine completedLine = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .taskId(20L)
                .refHeaderCode("GI-001")
                .state(ApplicationConstants.WmsTaskState.COMPLETED.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();
        when(taskLineRepo.streamAllByCompanyIdAndRefHeaderCode(1L, "GI-001"))
                .thenReturn(Stream.of(completedLine));
        when(taskRepo.findByCompanyIdAndId(1L, 20L))
                .thenReturn(Optional.of(completed));
        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L))
                .thenReturn(List.of(completedLine));
        when(taskRepo.save(any(WmsTask.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(taskLineRepo.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        service.cancelPickingForGi(context, 10L, "GI-001");

        verify(locationMovementService).putBack(context, 10L, "GI-001");
        assertEquals(ApplicationConstants.WmsTaskState.CANCELLED.getCode(), completed.getState());
        assertEquals(ApplicationConstants.STATUS_CANCELLED, completed.getStatus());
        assertEquals(ApplicationConstants.WmsTaskState.CANCELLED.getCode(), completedLine.getState());
        assertEquals(ApplicationConstants.STATUS_CANCELLED, completedLine.getStatus());
        verify(taskLineRepo).saveAll(List.of(completedLine));
        verify(taskRepo).save(completed);
    }

    @Test
    void cancellingOneGiKeepsOtherGiLinesInSharedPickingActive() {
        WmsTask sharedTask = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .code("TSK-PICK-SHARED")
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .state(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();
        WmsTaskLine cancelledGiLine = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .taskId(20L)
                .refHeaderCode("GI-001")
                .state(ApplicationConstants.WmsTaskState.COMPLETED.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();
        WmsTaskLine otherGiLine = WmsTaskLine.builder()
                .id(31L)
                .companyId(1L)
                .taskId(20L)
                .refHeaderCode("GI-002")
                .state(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();

        when(taskLineRepo.streamAllByCompanyIdAndRefHeaderCode(1L, "GI-001"))
                .thenReturn(Stream.of(cancelledGiLine));
        when(taskRepo.findByCompanyIdAndId(1L, 20L)).thenReturn(Optional.of(sharedTask));
        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L))
                .thenReturn(List.of(cancelledGiLine, otherGiLine));
        when(taskRepo.save(any(WmsTask.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(taskLineRepo.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        service.cancelPickingForGi(context, 10L, "GI-001");

        assertEquals(ApplicationConstants.WmsTaskState.CANCELLED.getCode(), cancelledGiLine.getState());
        assertEquals(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode(), otherGiLine.getState());
        assertEquals(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode(), sharedTask.getState());
        assertEquals(ApplicationConstants.STATUS_APPROVED, sharedTask.getStatus());
    }

    @Test
    void serializesPickingByTaskSourceLineAndPhysicalLocation() {
        WmsTaskLine line = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .taskId(20L)
                .itemId(6L)
                .siteId(2L)
                .warehouseId(3L)
                .lotId(7L)
                .fromLocationId(4L)
                .toLocationId(5L)
                .refType(ApplicationConstants.WmsRefType.GI.getCode())
                .refId(101L)
                .quantity(new BigDecimal("5"))
                .executedQuantity(BigDecimal.ZERO)
                .unit("EA")
                .build();
        WarehouseLocationDTO source = WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE)
                .id(4L)
                .code("SRC-01")
                .warehouseId(3L)
                .build();
        WarehouseLocationDTO staging = WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE)
                .id(5L)
                .code("STAGING-01")
                .warehouseId(3L)
                .build();
        LotMaster lot = LotMaster.builder()
                .id(7L)
                .code("LOT-01")
                .build();
        WmsTaskExecutionDTO execution =
                WmsTaskExecutionDTO.builder()
                        .taskLineId(30L)
                        .actualLocationCode("SRC-01")
                        .toLocationCode("STAGING-01")
                        .actualLotCode("LOT-01")
                        .actualQuantity(BigDecimal.ONE)
                        .idempotencyKey("PDA-001")
                        .build();

        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L))
                .thenReturn(List.of(line));
        when(mdCatalog.physicalLocationsByCodes(context,
                Set.of("SRC-01", "STAGING-01")
        )).thenReturn(Stream.of(source, staging).collect(Collectors.toMap(WarehouseLocationDTO::getCode, Function.identity(), (first, second) -> first)));
        when(lotMasterRepo.findAllByCompanyIdAndCodeIn(1L, Set.of("LOT-01")))
                .thenReturn(List.of(lot));
        when(invTransactionRepo.findAllByCompanyIdAndIdIn(1L, Set.of(101L)))
                .thenReturn(List.of());
        when(redisLockService.executeMultiLock(
                anyList(),
                any(),
                eq(0),
                eq(0L)
        )).thenReturn(WmsTaskDTO.builder().id(20L).build());

        service.executeTask(context, 20L, List.of(execution));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> keysCaptor = ArgumentCaptor.forClass(List.class);
        verify(redisLockService).executeMultiLock(
                keysCaptor.capture(),
                any(),
                eq(0),
                eq(0L)
        );

        List<String> keys = keysCaptor.getValue();
        assertTrue(keys.contains(RedisLockService.LockKeyBuilder.wmsTask(1L, 20L)));
        assertTrue(keys.contains(RedisLockService.LockKeyBuilder.wmsSourceLine(
                1L,
                ApplicationConstants.WmsRefType.GI.getCode(),
                101L
        )));
        assertTrue(keys.contains(RedisLockService.LockKeyBuilder.itemLocation(
                1L,
                2L,
                3L,
                4L,
                6L,
                7L
        )));
        assertTrue(keys.contains(RedisLockService.LockKeyBuilder.itemLocation(
                1L,
                2L,
                3L,
                5L,
                6L,
                7L
        )));
        assertTrue(keys.contains(RedisLockService.LockKeyBuilder.wmsPickingPool(1L, 2L, 3L, 6L)));
    }

    @ParameterizedTest
    @CsvSource({"execute, REQ-GI", "approve, REQ-GI", "execute, GR", "approve, GR"})
    void pickingAndPutAwayUseSameStockPoolLock(String phase, String referenceType) {
        WmsTaskLine line = WmsTaskLine.builder()
                .id(30L).taskId(20L).itemId(6L).siteId(2L).warehouseId(3L)
                .refType(referenceType).refId(101L)
                .build();
        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L)).thenReturn(List.of(line));
        when(redisLockService.executeMultiLock(anyList(), any(), eq(0), eq(0L))).thenReturn(null);

        if ("execute".equals(phase)) {
            service.executeTask(context, 20L, List.of());
        } else {
            service.approveTask(context, 20L);
        }

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
        verify(redisLockService).executeMultiLock(keys.capture(), any(), eq(0), eq(0L));
        assertTrue(keys.getValue().contains(
                RedisLockService.LockKeyBuilder.wmsPickingPool(1L, 2L, 3L, 6L)));
        assertTrue(keys.getValue().contains(
                RedisLockService.LockKeyBuilder.itemWarehouse(1L, 6L, 2L, 3L, null)));
    }

    @Test
    void automaticPutAwayLocksStockPoolBeforeStartingTransaction() {
        InvHeader gr = InvHeader.builder().id(10L).build();
        InvTransaction source = InvTransaction.builder()
                .siteId(2L).warehouseId(3L).itemId(6L).build();
        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GR-001"))
                .thenReturn(Optional.of(gr));
        when(invTransactionRepo.findByCompanyIdAndInvHeaderIdIn(1L, Set.of(10L)))
                .thenReturn(List.of(source));
        when(redisLockService.executeMultiLock(anyList(), any(), eq(0), eq(0L))).thenReturn(null);

        service.autoCompletePutAwayAfterGrApproval(context, "GR-001");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> keys = ArgumentCaptor.forClass(List.class);
        verify(redisLockService).executeMultiLock(keys.capture(), any(), eq(0), eq(0L));
        assertTrue(keys.getValue().contains(
                RedisLockService.LockKeyBuilder.wmsPickingPool(1L, 2L, 3L, 6L)));
        assertTrue(keys.getValue().contains(
                RedisLockService.LockKeyBuilder.wmsSourceHeader(1L, "GR", "GR-001")));
        assertTrue(keys.getValue().contains(
                RedisLockService.LockKeyBuilder.itemWarehouse(1L, 6L, 2L, 3L, null)));
        verifyNoInteractions(transactionTemplate);
    }

    private InvHeader goodsIssue(String requestSourceType, Integer status) {
        InvHeader header = InvHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("GI-001")
                .transaction(ApplicationConstants.TransactionType.GI.getValue())
                .requestSourceType(requestSourceType)
                .status(status)
                .build();
        if (ApplicationConstants.STATUS_APPROVED.equals(status)) {
            header.markWmsGiExecutionState(InvHeader.WMS_GI_RELEASED);
        }
        return header;
    }

    private RequestPickingSource mockRequestPickingSource(
            Integer requestStatus,
            String requestState
    ) {
        return mockRequestPickingSource(requestStatus, requestState, null);
    }

    private RequestPickingSource mockRequestPickingSource(
            Integer requestStatus,
            String requestState,
            Long officialLocation
    ) {
        mockPickingPlanStock(new BigDecimal("20"),
                List.of(physicalStock(200L, 7L, new BigDecimal("20"))), officialLocation);
        WmsTask task = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .code("TSK-PICK-REQ-GI-001")
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .status(ApplicationConstants.STATUS_NEW)
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .build();
        WmsTaskLine taskLine = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .taskId(20L)
                .requestHeaderId(10L)
                .requestAllocationId(500L)
                .inventoryStockId(600L)
                .inventoryLocationId(officialLocation)
                .siteId(2L)
                .warehouseId(3L)
                .itemId(6L)
                .lotId(7L)
                .fromLocationId(200L)
                .refType(ApplicationConstants.WmsRefType.REQ_GI.getCode())
                .refHeaderCode("REQ-GI-001")
                .refId(101L)
                .quantity(new BigDecimal("5"))
                .build();
        WmsRequestLine requestLine = WmsRequestLine.builder()
                .id(101L)
                .companyId(1L)
                .headerId(10L)
                .headerCode("REQ-GI-001")
                .locationId(officialLocation)
                .itemId(6L)
                .siteId(2L)
                .warehouseId(3L)
                .build();
        WmsRequestHeader requestHeader = WmsRequestHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("REQ-GI-001")
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .status(requestStatus)
                .state(requestState)
                .build();
        ItemWarehouseAllocation allocation = ItemWarehouseAllocation.builder()
                .id(500L)
                .companyId(1L)
                .headerId(10L)
                .transactionId(101L)
                .itemWarehouseId(600L)
                .locationId(officialLocation)
                .itemId(6L)
                .siteId(2L)
                .warehouseId(3L)
                .type(ApplicationConstants.AllocationType.REQ_GI.getValue())
                .state(ApplicationConstants.AllocationState.CONFIRMED.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
        WmsRequestFulfillment fulfillment = WmsRequestFulfillment.builder()
                .id(700L)
                .companyId(1L)
                .requestHeaderId(10L)
                .requestLineId(101L)
                .requestAllocationId(500L)
                .taskId(20L)
                .taskLineId(30L)
                .documentType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .state(ApplicationConstants.WmsFulfillmentState.PICKING_PLANNED.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();

        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L))
                .thenReturn(List.of(taskLine));
        when(taskRepo.findFirstByCompanyIdAndId(1L, 20L))
                .thenReturn(Optional.of(task));
        when(requestLineRepo.findAllByCompanyIdAndIdIn(1L, Set.of(101L)))
                .thenReturn(List.of(requestLine));
        when(requestHeaderRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(10L)))
                .thenReturn(Stream.of(requestHeader));
        when(itemWarehouseAllocationRepo.findByCompanyIdAndIdIn(1L, Set.of(500L)))
                .thenReturn(Stream.of(allocation));
        when(requestFulfillmentRepo.streamAllByCompanyIdAndTaskLineIdIn(
                1L,
                Set.of(30L)
        )).thenAnswer(ignored -> Stream.of(fulfillment));
        LotMaster lot = pickingLot();
        lot.setLocationId(officialLocation);
        lot.setStatus(ApplicationConstants.STATUS_ACTIVE);
        lenient().when(lotMasterRepo.findAllByCompanyIdAndIdIn(1L, Set.of(7L)))
                .thenReturn(List.of(lot));
        lenient().when(mdCatalog.locationsByIds(context, Set.of(200L)))
                .thenReturn(Stream.of(WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE).id(200L).code("BIN-01")
                        .warehouseId(3L).isLeaf(true).build()).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));

        return new RequestPickingSource(task, taskLine);
    }

    private record RequestPickingSource(
            WmsTask task,
            WmsTaskLine line
    ) {
    }

    private InvHeader releasedGoodsIssue(Long id, String code) {
        InvHeader header = InvHeader.builder()
                .id(id)
                .companyId(1L)
                .code(code)
                .transaction(ApplicationConstants.TransactionType.GI.getValue())
                .requestSourceType(ApplicationConstants.InventoryRequestSource.DIRECT.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();
        header.markWmsGiExecutionState(InvHeader.WMS_GI_RELEASED);
        return header;
    }

    private InvTransaction pickingTransactionEntity(
            Long id,
            Long headerId,
            BigDecimal quantity
    ) {
        return InvTransaction.builder()
                .id(id)
                .companyId(1L)
                .invHeaderId(headerId)
                .siteId(2L)
                .warehouseId(3L)
                .itemId(6L)
                .quantity(quantity)
                .build();
    }

    private InvTransactionDTO pickingTransaction(Long id, BigDecimal quantity, Long oldLocationId) {
        return InvTransactionDTO.builder()
                .id(id)
                .siteId(2L)
                .warehouseId(3L)
                .locationId(oldLocationId)
                .itemId(6L)
                .lotId(7L)
                .quantity(quantity)
                .unit("EA")
                .build();
    }

    private ItemLocation physicalStock(Long locationId, Long lotId, BigDecimal available) {
        return ItemLocation.builder()
                .id(locationId + 1000L)
                .companyId(1L)
                .siteId(2L)
                .warehouseId(3L)
                .locationId(locationId)
                .itemId(6L)
                .lotId(lotId)
                .onHand(available)
                .available(available)
                .unit("EA")
                .build();
    }

    private WmsRequestLine requestPickingLine(
            Long officialLocationId,
            BigDecimal quantity
    ) {
        return WmsRequestLine.builder()
                .id(101L)
                .companyId(1L)
                .headerId(10L)
                .headerCode("REQ-GI-001")
                .siteId(2L)
                .warehouseId(3L)
                .locationId(officialLocationId)
                .itemId(6L)
                .lotId(7L)
                .reqQuantity(quantity)
                .unit("EA")
                .build();
    }

    private ItemWarehouseAllocation requestAllocation(
            Long officialLocationId,
            BigDecimal quantity
    ) {
        return ItemWarehouseAllocation.builder()
                .id(500L)
                .companyId(1L)
                .headerId(10L)
                .transactionId(101L)
                .itemWarehouseId(600L)
                .siteId(2L)
                .warehouseId(3L)
                .locationId(officialLocationId)
                .itemId(6L)
                .reservedQuantity(quantity)
                .remainingQuantity(quantity)
                .type(ApplicationConstants.AllocationType.REQ_GI.getValue())
                .state(ApplicationConstants.AllocationState.CONFIRMED.name())
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
    }

    private void mockRequestPickingGeneration(
            WmsRequestLine requestLine,
            ItemWarehouseAllocation allocation,
            List<ItemLocation> physicalStocks
    ) {
        mockRequestPickingGeneration("REQ-GI-001", requestLine, allocation, physicalStocks);
    }

    private void mockRequestPickingGeneration(
            String requestCode,
            WmsRequestLine requestLine,
            ItemWarehouseAllocation allocation,
            List<ItemLocation> physicalStocks
    ) {
        WmsRequestHeader request = WmsRequestHeader.builder()
                .id(10L)
                .companyId(1L)
                .code(requestCode)
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();

        when(requestHeaderRepo.findByCompanyIdAndCode(1L, requestCode))
                .thenReturn(Optional.of(request));
        when(requestLineRepo.findByCompanyIdAndHeaderId(1L, 10L))
                .thenReturn(List.of(requestLine));
        when(taskRepo.streamAllByReference(
                1L,
                ApplicationConstants.WmsTaskType.PICKING.getCode(),
                requestCode
        )).thenAnswer(ignored -> Stream.empty());
        when(itemWarehouseAllocationRepo.findData(
                eq(1L),
                eq(Set.of(10L)),
                eq(Set.of(101L)),
                eq(ApplicationConstants.AllocationType.REQ_GI.getValue()),
                any()
        )).thenAnswer(ignored -> Stream.of(allocation));
        when(requestFulfillmentRepo.streamAllByCompanyIdAndRequestLineIdIn(
                1L,
                Set.of(101L)
        )).thenAnswer(ignored -> Stream.empty());
        when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                1L,
                Set.of(2L),
                Set.of(3L),
                Set.of(6L)
        )).thenAnswer(ignored -> physicalStocks.stream());
        LotMaster sourceLot = pickingLot();
        sourceLot.setStatus(ApplicationConstants.STATUS_ACTIVE);
        sourceLot.setLocationId(allocation.getLocationId());
        sourceLot.setAvailable(physicalStocks.stream().map(ItemLocation::getOnHand).reduce(BigDecimal.ZERO, BigDecimal::add));
        when(lotMasterRepo.streamPickingLots(1L, Set.of(2L), Set.of(3L), Set.of(6L)))
                .thenAnswer(ignored -> Stream.of(sourceLot));
        Mockito.lenient().when(mdCatalog.locationsByIds(eq(context), any()))
                .thenAnswer(ignored -> physicalStocks.stream().map(stock -> WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE)
                        .id(stock.getLocationId()).warehouseId(3L).code("LOC-" + stock.getLocationId()).isLeaf(true).build()).distinct().collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        when(taskRepo.save(any(WmsTask.class))).thenAnswer(invocation -> {
            WmsTask task = invocation.getArgument(0);
            if (task.getId() == null) {
                task.setId(20L);
            }
            return task;
        });
        when(taskLineRepo.saveAll(anyList())).thenAnswer(invocation -> {
            List<WmsTaskLine> lines = invocation.getArgument(0);
            long id = 30L;
            for (WmsTaskLine line : lines) {
                if (line.getId() == null) {
                    line.setId(id++);
                }
            }
            return lines;
        });
        when(requestFulfillmentRepo.saveAll(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(redisLockService.executeMultiLock(anyList(), any(), eq(2), eq(100L)))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(1)).get());
    }

    private LotMaster pickingLot() {
        return LotMaster.builder()
                .id(7L)
                .companyId(1L)
                .code("LOT-01")
                .siteId(2L)
                .warehouseId(3L)
                .itemId(6L)
                .available(new BigDecimal("20"))
                .unit("EA")
                .build();
    }

    private void mockPhysicalStock(Long currentLocationId, BigDecimal available) {
        ItemLocation stock = physicalStock(currentLocationId, 7L, available);
        LotMaster lot = pickingLot();
        when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndItemIdIn(
                1L, Set.of(2L), Set.of(3L), Set.of(6L)
        )).thenReturn(Stream.of(stock));
        when(lotMasterRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(7L)))
                .thenAnswer(invocation -> Stream.of(lot));
    }

    private TenantWmsConfig enabledLogistics() {
        return TenantWmsConfig.builder()
                .companyId(1L)
                .enableWarehouseLogistics(true)
                .build();
    }
}
