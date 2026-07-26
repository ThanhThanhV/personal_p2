package com.xdp.inv.wms.operation.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.repository.WarehouseRepo;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.handler.process_save.WmsTaskProcessSaveHandler;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import com.xdp.scm_inv.sdk.client.WarehouseLocationClient;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsTaskServicePickingTest {

    @Mock private WmsTaskRepo taskRepo;
    @Mock private WmsTaskLineRepo taskLineRepo;
    @Mock private WmsRequestHeaderRepo requestHeaderRepo;
    @Mock private InvHeaderRepo invHeaderRepo;
    @Mock private InvTransactionRepo invTransactionRepo;
    @Mock private LotTransactionRepo lotTransactionRepo;
    @Mock private LotMasterRepo lotMasterRepo;
    @Mock private ItemRepo itemRepo;
    @Mock private WarehouseRepo warehouseRepo;
    @Mock private WarehouseLocationRepo warehouseLocationRepo;
    @Mock private SiteRepo siteRepo;
    @Mock private ItemClient itemClient;
    @Mock private SiteClient siteClient;
    @Mock private WarehouseClient warehouseClient;
    @Mock private WarehouseLocationClient warehouseLocationClient;
    @Mock private WmsConfigService wmsConfigService;
    @Mock private WmsGiExecutionPolicyService giExecutionPolicyService;
    @Mock private WmsTaskTransitionService transitionService;
    @Mock private RedisLockService redisLockService;
    @Mock private TransactionTemplate transactionTemplate;
    @Mock private PickingLocationMovementService locationMovementService;

    private WmsTaskService service;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        service = new WmsTaskService(
                taskRepo,
                taskLineRepo,
                requestHeaderRepo,
                invHeaderRepo,
                invTransactionRepo,
                lotTransactionRepo,
                lotMasterRepo,
                itemRepo,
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
                locationMovementService
        );
        context = RequestContext.of(1L, "tester");
        lenient().when(wmsConfigService.getWmsConfig(any()))
                .thenReturn(enabledLogistics());
        lenient().when(giExecutionPolicyService.requiresLocalPicking(
                        any(RequestContext.class),
                        any(InvHeader.class)
                ))
                .thenReturn(true);
    }

    @Test
    void generatesPickingTaskForPendingDirectGi() {
        InvHeader directGi = goodsIssue(
                ApplicationConstants.InventoryRequestSource.DIRECT.getCode(),
                ApplicationConstants.STATUS_PENDING
        );
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .id(101L)
                .quantity(new BigDecimal("5"))
                .unit("EA")
                .build();

        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GI-001"))
                .thenReturn(Optional.of(directGi));
        when(taskRepo.findByCompanyIdAndCode(1L, "TSK-PICK-GI-001"))
                .thenReturn(Optional.empty());
        when(invTransactionRepo.getInvTransactionDTOsBy(1L, 10L, true))
                .thenReturn(Stream.of(transaction));
        when(taskRepo.save(any(WmsTask.class))).thenAnswer(invocation -> invocation.getArgument(0));
        when(taskLineRepo.saveAll(anyList())).thenAnswer(invocation -> invocation.getArgument(0));

        WmsTaskDTO result = service.generatePickingTask(context, "GI-001");

        assertEquals(ApplicationConstants.WmsTaskType.PICKING.getCode(), result.getTaskType());
        assertEquals(1, result.getLines().size());
        assertEquals(transaction.getQuantity(), result.getLines().getFirst().getQuantity());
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
    void createsRetryTaskAfterPreviousPickingWasCancelled() {
        InvHeader directGi = goodsIssue(
                ApplicationConstants.InventoryRequestSource.DIRECT.getCode(),
                ApplicationConstants.STATUS_PENDING
        );
        WmsTask cancelledTask = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .code("TSK-PICK-GI-001")
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .state(ApplicationConstants.WmsTaskState.CANCELLED.getCode())
                .status(ApplicationConstants.STATUS_CANCELLED)
                .build();
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .id(101L)
                .quantity(new BigDecimal("5"))
                .unit("EA")
                .build();

        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GI-001"))
                .thenReturn(Optional.of(directGi));
        when(taskRepo.streamAllByReference(
                1L,
                ApplicationConstants.WmsTaskType.PICKING.getCode(),
                "GI-001"
        )).thenReturn(Stream.of(cancelledTask));
        when(invTransactionRepo.getInvTransactionDTOsBy(1L, 10L, true))
                .thenReturn(Stream.of(transaction));
        when(taskRepo.save(any(WmsTask.class)))
                .thenAnswer(invocation -> invocation.getArgument(0));
        when(taskLineRepo.saveAll(anyList()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        WmsTaskDTO result = service.generatePickingTask(context, "GI-001");

        assertTrue(result.getCode().startsWith("TSK-PICK-GI-001-R"));
        assertTrue(result.getCode().length() <= 50);
    }

    @Test
    void acceptsCompletedPickingGateForDirectGi() {
        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GI-001"))
                .thenReturn(Optional.of(goodsIssue(
                        ApplicationConstants.InventoryRequestSource.DIRECT.getCode(),
                        ApplicationConstants.STATUS_PENDING
                )));

        WmsTask task = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .code("TSK-PICK-GI-001")
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .state(ApplicationConstants.WmsTaskState.COMPLETED.getCode())
                .build();
        WmsTaskLine line = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .taskId(20L)
                .refId(101L)
                .quantity(new BigDecimal("5"))
                .executedQuantity(new BigDecimal("5"))
                .state(ApplicationConstants.WmsTaskState.COMPLETED.getCode())
                .build();
        InvTransaction transaction = InvTransaction.builder()
                .id(101L)
                .companyId(1L)
                .invHeaderId(10L)
                .itemId(1L)
                .siteId(1L)
                .warehouseId(1L)
                .quantity(new BigDecimal("5"))
                .build();
        LotTransaction lotTransaction = LotTransaction.builder()
                .id(201L)
                .companyId(1L)
                .invTransactionId(101L)
                .itemId(1L)
                .siteId(1L)
                .warehouseId(1L)
                .quantity(new BigDecimal("5"))
                .build();

        when(taskRepo.findByCompanyIdAndCode(1L, "TSK-PICK-GI-001"))
                .thenReturn(Optional.of(task));
        when(taskLineRepo.findByCompanyIdAndTaskId(1L, 20L)).thenReturn(List.of(line));
        when(invTransactionRepo.streamAllByCompanyIdAndIdIn(1L, java.util.Set.of(101L)))
                .thenReturn(Stream.of(transaction));
        when(lotTransactionRepo.findByCompanyIdAndInvTransactionIdIn(
                1L, java.util.Set.of(101L)))
                .thenReturn(Stream.of(lotTransaction));

        assertDoesNotThrow(() -> service.validatePickingCompletedForGi(context, "GI-001"));
    }

    @Test
    void rejectsGoodsIssueWhenPickingTaskIsNotCompleted() {
        when(invHeaderRepo.findByCompanyIdAndCode(1L, "GI-001"))
                .thenReturn(Optional.of(goodsIssue(
                        ApplicationConstants.InventoryRequestSource.DIRECT.getCode(),
                        ApplicationConstants.STATUS_PENDING
                )));

        WmsTask task = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .code("TSK-PICK-GI-001")
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .state(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode())
                .build();

        when(taskRepo.findByCompanyIdAndCode(1L, "TSK-PICK-GI-001"))
                .thenReturn(Optional.of(task));

        assertThrows(
                BusinessException.class,
                () -> service.validatePickingCompletedForGi(context, "GI-001")
        );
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
        when(warehouseLocationRepo.findByCompanyIdAndCodeIn(
                1L,
                Set.of("SRC-01", "STAGING-01")
        )).thenReturn(Stream.of(source, staging));
        when(lotMasterRepo.findByCompanyIdAndCodeIn(1L, Set.of("LOT-01")))
                .thenReturn(Stream.of(lot));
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
        return InvHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("GI-001")
                .transaction(ApplicationConstants.TransactionType.GI.getValue())
                .requestSourceType(requestSourceType)
                .status(status)
                .build();
    }

    private TenantWmsConfig enabledLogistics() {
        return TenantWmsConfig.builder()
                .companyId(1L)
                .enableWarehouseLogistics(true)
                .build();
    }
}
