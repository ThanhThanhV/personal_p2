package com.xdp.inv.wms.operation.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.operation.dto.WmsPickingPlanLineRequest;
import com.xdp.inv.wms.operation.dto.WmsPickingPlanRequest;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskLineDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskRequest;
import com.xdp.inv.wms.operation.handler.process_save.WmsTaskProcessSaveHandler;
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
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.client.WarehouseLocationClient;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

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
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsTaskServicePickingTest {

    @Mock private WmsTaskRepo taskRepo;
    @Mock private WmsTaskLineRepo taskLineRepo;
    @Mock private WmsPickingExecutionRepo pickingExecutionRepo;
    @Mock private WmsPickingIssueLinkRepo pickingIssueLinkRepo;
    @Mock private WmsTransferExecutionRepo transferExecutionRepo;
    @Mock private WmsRequestHeaderRepo requestHeaderRepo;
    @Mock private WmsRequestLineRepo requestLineRepo;
    @Mock private WmsRequestFulfillmentRepo requestFulfillmentRepo;
    @Mock private ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    @Mock private InvHeaderRepo invHeaderRepo;
    @Mock private InvTransactionRepo invTransactionRepo;
    @Mock private LotTransactionRepo lotTransactionRepo;
    @Mock private LotMasterRepo lotMasterRepo;
    @Mock private ItemLocationRepo itemLocationRepo;
    @Mock private ItemRepo itemRepo;
    @Mock private ItemService itemService;
    @Mock private WarehouseRepo warehouseRepo;
    @Mock private WarehouseLocationRepo warehouseLocationRepo;
    @Mock private SiteRepo siteRepo;
    @Mock private ItemClient itemClient;
    @Mock private SiteClient siteClient;
    @Mock private WarehouseClient warehouseClient;
    @Mock private WarehouseLocationClient warehouseLocationClient;
    @Mock private WmsConfigService wmsConfigService;
    @Mock private WmsGiExecutionPolicyService giExecutionPolicyService;
    @Mock private WmsTaskWorkflowService transitionService;
    @Mock private RedisLockService redisLockService;
    @Mock private TransactionTemplate transactionTemplate;
    @Mock private PickingLocationMovementService locationMovementService;
    @Mock private TransferLocationMovementService transferLocationMovementService;
    @Mock private WmsPickingFulfillmentService pickingFulfillmentService;
    @Mock private WmsPutAwayTaskService putAwayLotService;
    @Mock private WmsTaskExecutionService taskExecutionService;
    @Mock private WmsTaskCommandService taskCommandService;

    private WmsTaskService service;
    private WmsTransferTaskService transferLifecycleService;
    private WmsPickingTaskService requestPickingPlanningService;
    private WmsTaskQueryService taskQueryService;
    private WmsTransferReferenceValidator transferReferenceValidator;
    private RequestContext context;

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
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
        ReflectionTestUtils.setField(itemService, "itemRepo", itemRepo);
        doCallRealMethod().when(itemService).validateActiveItems(context, Set.of(6L));
        when(itemRepo.findItemDTOByIds(1L, Set.of(6L))).thenAnswer(call -> Stream.of(
                ItemDTO.builder().id(6L).code("ITEM-01").status(status).itemType(itemType).build()));

        BusinessException submitError = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "startRequestLocked", context, 20L));
        assertEquals(code, submitError.getCode());
        task.setStatus(ApplicationConstants.STATUS_PENDING);
        BusinessException approvalError = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "approveAndAutoExecutePlannedTask", context, 20L));
        assertEquals(code, approvalError.getCode());
        assertEquals(ApplicationConstants.STATUS_PENDING, task.getStatus());
        verify(itemRepo, times(2)).findItemDTOByIds(1L, Set.of(6L));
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
        ReflectionTestUtils.setField(itemService, "itemRepo", itemRepo);
        doCallRealMethod().when(itemService).validateActiveItems(context, Set.of(6L));
        when(itemRepo.findItemDTOByIds(1L, Set.of(6L))).thenReturn(Stream.of(
                ItemDTO.builder().id(6L).code("ITEM-01").status(0).build()));

        BusinessException error = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "validateTaskLineInputs", context, List.of(dto), references, Map.of(30L, existing)));
        assertEquals("6403", error.getCode());
        verify(itemRepo).findItemDTOByIds(1L, Set.of(6L));
        verify(itemService, never()).findMapByIds(any(), any());
        verifyNoInteractions(itemClient);
    }

    @Test
    void partialTaskUpdateChecksRetainedLinesAndSkipsItemsBeingReplaced() {
        WmsTaskLineDTO dto = WmsTaskLineDTO.builder().id(30L).itemCode("ACTIVE").build();
        when(itemService.findMapByCodes(context, Set.of("ACTIVE")))
                .thenReturn(Map.of("ACTIVE", ItemDTO.builder().id(7L).code("ACTIVE").status(1).build()));
        Object references = ReflectionTestUtils.invokeMethod(service, "loadTaskLineReferences", context, List.of(dto));
        ReflectionTestUtils.setField(itemService, "itemRepo", itemRepo);
        doCallRealMethod().when(itemService).validateActiveItems(context, Set.of(6L));
        when(itemRepo.findItemDTOByIds(1L, Set.of(6L))).thenReturn(Stream.of(
                ItemDTO.builder().id(6L).code("INACTIVE").status(0).build()));

        Map<Long, WmsTaskLine> existing = Map.of(
                30L, WmsTaskLine.builder().id(30L).itemId(8L).build(),
                31L, WmsTaskLine.builder().id(31L).itemId(6L).build(),
                32L, WmsTaskLine.builder().id(32L).itemId(6L).build());
        BusinessException error = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "validateTaskLineInputs", context, List.of(dto), references, existing));
        assertEquals("6403", error.getCode());
        verify(itemRepo).findItemDTOByIds(1L, Set.of(6L));
        verify(itemService, never()).findMapByIds(any(), any());
        verifyNoInteractions(itemClient);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"0,item,6403", "1,service,6413", "1,asset,6413"})
    void taskSaveChecksItemAlreadyResolvedByCode(int status, String type, String code) {
        WmsTaskLineDTO dto = WmsTaskLineDTO.builder().itemCode("ITEM-01").unit("EA")
                .quantity(BigDecimal.ONE).build();
        when(itemService.findMapByCodes(context, Set.of("ITEM-01")))
                .thenReturn(Map.of("ITEM-01", ItemDTO.builder().id(6L).code("ITEM-01").status(status).itemType(type).build()));
        Object references = ReflectionTestUtils.invokeMethod(service, "loadTaskLineReferences", context, List.of(dto));

        BusinessException error = assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(
                service, "validateTaskLineInputs", context, List.of(dto), references, Map.of()));
        assertEquals(code, error.getCode());
        verify(itemService).findMapByCodes(context, Set.of("ITEM-01"));
        verifyNoInteractions(itemClient);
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
                itemLocationRepo,
                warehouseLocationRepo,
                itemClient,
                itemService,
                siteClient,
                warehouseClient,
                warehouseLocationClient,
                wmsConfigService,
                redisLockService,
                transactionTemplate
        );
        taskQueryService = new WmsTaskQueryService(
                taskRepo,
                taskLineRepo,
                pickingExecutionRepo,
                requestFulfillmentRepo,
                invHeaderRepo,
                invTransactionRepo,
                lotMasterRepo,
                itemClient,
                siteClient,
                warehouseClient,
                warehouseLocationClient,
                wmsConfigService
        );
        transferReferenceValidator = new WmsTransferReferenceValidator(
                lotMasterRepo,
                warehouseLocationRepo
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
                itemRepo,
                itemService,
                warehouseRepo,
                warehouseLocationRepo,
                siteRepo,
                itemClient,
                siteClient,
                warehouseClient,
                warehouseLocationClient,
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
                transferReferenceValidator
        );
        context = RequestContext.of(1L, "tester");
        lenient().when(wmsConfigService.getWmsConfig(any()))
                .thenReturn(enabledLogistics());
        lenient().when(giExecutionPolicyService.requiresLocalPicking(
                        any(RequestContext.class),
                        any(InvHeader.class)
                ))
                .thenReturn(true);
        lenient().when(itemClient.getMapByID(any(), any())).thenReturn(Map.of());
        lenient().when(siteClient.getMapByID(any(), any())).thenReturn(Map.of());
        lenient().when(warehouseClient.getMapByID(any(), any())).thenReturn(Map.of());
        lenient().when(warehouseLocationClient.getMapByID(any(), any())).thenReturn(Map.of());
        lenient().when(requestFulfillmentRepo.streamAllByCompanyIdAndTaskLineIdIn(
                        any(),
                        any()
                ))
                .thenAnswer(ignored -> Stream.empty());
        lenient().when(redisLockService.execute(any(), any()))
                .thenAnswer(invocation -> ((Supplier<?>) invocation.getArgument(1)).get());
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

    @Test
    void resolvesRequestPickingSourceCodeToPersistedLocationId() {
        WmsPickingPlanLineRequest selection = new WmsPickingPlanLineRequest();
        selection.setFromLocationCode("BIN-A-01");
        WmsRequestLine requestLine = WmsRequestLine.builder()
                .warehouseId(2L)
                .build();
        WarehouseLocation location = WarehouseLocation.builder()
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
        WarehouseLocation location = WarehouseLocation.builder()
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
        when(invTransactionRepo.getInvTransactionDTOsBy(1L, 10L, true))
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
        when(invTransactionRepo.getInvTransactionDTOsBy(1L, 10L, true))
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
        when(invTransactionRepo.getInvTransactionDTOsBy(1L, 10L, true))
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
        Item item = Item.builder().id(6L).companyId(1L).code("ITEM-01").build();
        Warehouse warehouse = Warehouse.builder()
                .id(3L).companyId(1L).siteId(2L).code("WH-01").build();
        Site site = Site.builder()
                .id(2L).companyId(1L).isLocation(true).build();
        WarehouseLocation sourceLocation = WarehouseLocation.builder()
                .id(40L).companyId(1L).warehouseId(3L).code("SOURCE").isLeaf(true).build();
        WarehouseLocation targetLocation = WarehouseLocation.builder()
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
        when(itemService.findMapByCodes(context, Set.of("ITEM-01")))
                .thenReturn(Map.of("ITEM-01", item.toItemDto()));
        when(warehouseRepo.findByCompanyIdAndCodeIn(1L, Set.of("WH-01")))
                .thenReturn(Stream.of(warehouse));
        when(warehouseLocationRepo.findByCompanyIdAndCodeIn(1L, Set.of("TARGET")))
                .thenReturn(Stream.of(targetLocation));
        when(warehouseRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(3L)))
                .thenReturn(Stream.of(warehouse));
        when(warehouseLocationRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(40L, 50L)))
                .thenReturn(Stream.of(sourceLocation, targetLocation));
        when(siteRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(2L)))
                .thenReturn(Stream.of(site));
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
        when(invTransactionRepo.getInvTransactionDTOsBy(1L, 10L, true))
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
        verify(taskRepo, org.mockito.Mockito.never()).save(any(WmsTask.class));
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

    @Test
    void approvesRequestPickingOnlyWhileRequestSourceIsStillValid() {
        RequestPickingSource source = mockRequestPickingSource(
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
        );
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

        WmsTask result = service.approveTask(context, source.task().getId());

        assertEquals(ApplicationConstants.STATUS_APPROVED, result.getStatus());
        verify(transitionService).approve(context, source.task().getId());
        verify(invTransactionRepo, never())
                .streamAllByCompanyIdAndIdIn(any(), any());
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
        when(invTransactionRepo.getInvTransactionDTOsBy(1L, 10L, true))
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
        WarehouseLocation source = WarehouseLocation.builder()
                .id(4L)
                .code("SRC-01")
                .warehouseId(3L)
                .build();
        WarehouseLocation staging = WarehouseLocation.builder()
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
        when(warehouseLocationRepo.findAllByCompanyIdAndCodeIn(
                1L,
                Set.of("SRC-01", "STAGING-01")
        )).thenReturn(List.of(source, staging));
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
        WmsRequestHeader request = WmsRequestHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("REQ-GI-001")
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();

        when(requestHeaderRepo.findByCompanyIdAndCode(1L, "REQ-GI-001"))
                .thenReturn(Optional.of(request));
        when(requestLineRepo.findByCompanyIdAndHeaderId(1L, 10L))
                .thenReturn(List.of(requestLine));
        when(taskRepo.streamAllByReference(
                1L,
                ApplicationConstants.WmsTaskType.PICKING.getCode(),
                "REQ-GI-001"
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
