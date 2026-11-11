package com.xdp.inv.wms.operation.handler.process_save;

import java.util.function.Function;
import java.util.stream.Collectors;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionCodeRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.service.outbound.PickingLocationMovementService;
import com.xdp.inv.wms.operation.service.outbound.PickingLotTransactionService;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingStockService;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PickingTaskProcessSaveHandlerTest {

    @Mock
    private InvHeaderRepo invHeaderRepo;
    @Mock
    private InvTransactionRepo invTransactionRepo;
    @Mock
    private WmsRequestFulfillmentRepo fulfillmentRepo;
    @Mock
    private WmsRequestHeaderRepo requestHeaderRepo;
    @Mock
    private LotMasterRepo lotMasterRepo;
    @Mock
    private ItemLocationRepo itemLocationRepo;
    @Mock
    private WmsPickingExecutionRepo pickingExecutionRepo;
    @Mock
    private WmsPickingExecutionCodeRepo executionCodeRepo;
    @Mock
    private WmsConfigService configService;
    @Mock
    private PickingLocationMovementService movementService;
    @Mock
    private PickingLotTransactionService lotTransactionService;
    @Mock
    private MdInventoryCatalog mdCatalog;

    @Mock
    private WmsPickingStockService stockService;
    private PickingTaskProcessSaveHandler handler;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        handler = new PickingTaskProcessSaveHandler(
                invHeaderRepo,
                invTransactionRepo,
                fulfillmentRepo,
                requestHeaderRepo,
                lotMasterRepo,
                itemLocationRepo,
                pickingExecutionRepo,
                executionCodeRepo,
                configService,
                movementService,
                lotTransactionService, stockService
        );
        ReflectionTestUtils.setField(handler, "mdCatalog", mdCatalog);
        context = RequestContext.of(1L, "tester");
    }

    @Test
    void validatesPartialPickingForPendingDirectGiWithoutFulfillment() {
        WmsTask task = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .build();
        WmsTaskLine line = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .taskId(20L)
                .itemId(1L)
                .siteId(2L)
                .warehouseId(3L)
                .fromLocationId(4L)
                .lotId(5L)
                .refId(101L)
                .refType(ApplicationConstants.WmsRefType.GI.getCode())
                .refHeaderCode("GI-001")
                .quantity(new BigDecimal("5"))
                .executedQuantity(BigDecimal.ZERO)
                .unit("EA")
                .build();
        WmsTaskExecutionDTO execution = WmsTaskExecutionDTO.builder()
                .taskLineId(30L)
                .actualLocationCode("LOC-01")
                .actualLotCode("LOT-01")
                .actualQuantity(new BigDecimal("2"))
                .idempotencyKey("PDA-001")
                .build();
        WarehouseDTO warehouse = WarehouseDTO.builder().id(3L).siteId(2L).build();
        SiteDTO site = SiteDTO.builder().id(2L).isLocation(true).build();
        WarehouseLocationDTO location = WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE)
                .id(4L).warehouseId(3L).code("LOC-01").isLeaf(true).build();
        LotMaster lot = LotMaster.builder()
                .id(5L).code("LOT-01").itemId(1L).siteId(2L).warehouseId(3L)
                .locationId(4L).status(ApplicationConstants.STATUS_ACTIVE).available(new BigDecimal("5")).build();
        ItemLocation stock = ItemLocation.builder()
                .id(6L).companyId(1L).itemId(1L).siteId(2L).warehouseId(3L)
                .locationId(4L).lotId(5L).onHand(new BigDecimal("5")).build();
        InvTransaction transaction = InvTransaction.builder()
                .id(101L).companyId(1L).invHeaderId(10L).itemId(1L)
                .siteId(2L).warehouseId(3L).quantity(new BigDecimal("5")).build();
        InvHeader header = InvHeader.builder()
                .id(10L).companyId(1L).transaction(ApplicationConstants.TransactionType.GI.getValue())
                .requestSourceType(ApplicationConstants.InventoryRequestSource.DIRECT.getCode())
                .status(ApplicationConstants.STATUS_APPROVED).build();
        header.markWmsGiExecutionState(InvHeader.WMS_GI_RELEASED);

        when(configService.getWmsConfig(context)).thenReturn(TenantWmsConfig.builder()
                .pickingLocationMode(ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode())
                .build());
        when(mdCatalog.warehousesByIds(context, Set.of(3L)))
                .thenReturn(Stream.of(warehouse).collect(Collectors.toMap(WarehouseDTO::getId, Function.identity(), (first, second) -> first)));
        when(mdCatalog.sitesByIds(context, Set.of(2L)))
                .thenReturn(Stream.of(site).collect(Collectors.toMap(SiteDTO::getId, Function.identity(), (first, second) -> first)));
        when(mdCatalog.physicalLocationsByCodes(any(), anySet()))
                .thenAnswer(ignored -> Stream.of(location).collect(Collectors.toMap(WarehouseLocationDTO::getCode, Function.identity(), (first, second) -> first)));
        when(invTransactionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(101L)))
                .thenReturn(Stream.of(transaction));
        when(invHeaderRepo.findByCompanyIdAndIdIn(1L, Set.of(10L)))
                .thenReturn(Stream.of(header));
        when(pickingExecutionRepo.existsByCompanyIdAndIdempotencyKeyIn(
                anyLong(), anyCollection())).thenReturn(false);
        when(lotMasterRepo.findByCompanyIdAndCodeIn(1L, Set.of("LOT-01")))
                .thenReturn(Stream.of(lot));
        when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                anyLong(), anySet(), anySet(), anySet(), anySet()))
                .thenReturn(Stream.of(stock));
        when(pickingExecutionRepo.streamAllByCompanyIdAndLotIdInAndStateIn(
                anyLong(), anyCollection(), anySet())).thenReturn(Stream.empty());
        when(pickingExecutionRepo.streamAllByCompanyIdAndInvTransactionIdInAndStateIn(
                anyLong(), anyCollection(), anySet())).thenReturn(Stream.empty());
        when(fulfillmentRepo.streamAllByCompanyIdAndInvTransactionIdIn(
                anyLong(), anyCollection())).thenReturn(Stream.empty());

        assertDoesNotThrow(() -> handler.validate(
                context,
                task,
                List.of(line),
                List.of(execution)
        ));
    }

    @Test
    void updatesFulfillmentPickedQuantityForRequestBasedGi() {
        WmsRequestFulfillment fulfillment = WmsRequestFulfillment.builder()
                .id(70L)
                .companyId(1L)
                .invTransactionId(101L)
                .claimedQuantity(new BigDecimal("5"))
                .pickedQuantity(BigDecimal.ZERO)
                .issuedQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.CLAIMED.name())
                .build();
        WmsTaskLine delta = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .refId(101L)
                .executedQuantity(new BigDecimal("2"))
                .build();

        when(fulfillmentRepo.streamAllByCompanyIdAndInvTransactionIdIn(
                1L, Set.of(101L)))
                .thenReturn(Stream.of(fulfillment));

        handler.postProcess(
                context,
                WmsTask.builder().id(20L).companyId(1L).build(),
                List.of(delta)
        );

        assertEquals(new BigDecimal("2"), fulfillment.getPickedQuantity());
        assertEquals(
                ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                fulfillment.getState()
        );
        verify(fulfillmentRepo).saveAll(List.of(fulfillment));
        verify(lotTransactionService).synchronize(context, Set.of(101L));
    }

    @Test
    void completesFulfillmentAfterMultiplePartialPickingExecutions() {
        WmsRequestFulfillment fulfillment = WmsRequestFulfillment.builder()
                .id(70L)
                .companyId(1L)
                .invTransactionId(101L)
                .claimedQuantity(new BigDecimal("5"))
                .pickedQuantity(BigDecimal.ZERO)
                .issuedQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.CLAIMED.name())
                .build();
        WmsTaskLine firstDelta = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .refId(101L)
                .executedQuantity(new BigDecimal("2"))
                .build();
        WmsTaskLine secondDelta = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .refId(101L)
                .executedQuantity(new BigDecimal("3"))
                .build();

        when(fulfillmentRepo.streamAllByCompanyIdAndInvTransactionIdIn(
                1L,
                Set.of(101L)
        )).thenAnswer(ignored -> Stream.of(fulfillment));

        WmsTask task = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .build();
        handler.postProcess(context, task, List.of(firstDelta));
        handler.postProcess(context, task, List.of(secondDelta));

        assertEquals(new BigDecimal("5"), fulfillment.getPickedQuantity());
        assertEquals(
                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                fulfillment.getState()
        );
        verify(fulfillmentRepo, times(2)).saveAll(List.of(fulfillment));
        verify(lotTransactionService, times(2)).synchronize(
                context,
                Set.of(101L)
        );
    }

    @Test
    void rejectsPickingWhenActualLotBelongsToAnotherItem() {
        PickingValidationData data = directPicking(
                new BigDecimal("2"),
                new BigDecimal("5"),
                99L,
                3L
        );
        stubDirectPicking(data, false);

        assertThrows(
                BusinessException.class,
                () -> handler.validate(
                        context,
                        data.task(),
                        List.of(data.line()),
                        List.of(data.execution())
                )
        );
    }

    @Test
    void rejectsPickingWhenActualLocationBelongsToAnotherWarehouse() {
        PickingValidationData data = directPicking(
                new BigDecimal("2"),
                new BigDecimal("5"),
                1L,
                999L
        );
        stubDirectPicking(data, false);

        assertThrows(
                BusinessException.class,
                () -> handler.validate(
                        context,
                        data.task(),
                        List.of(data.line()),
                        List.of(data.execution())
                )
        );
    }

    @Test
    void rejectsPickingWhenMobileScansAnotherLocationThanPlanned() {
        PickingValidationData data = directPicking(
                new BigDecimal("2"),
                new BigDecimal("5"),
                1L,
                3L
        );
        data.line().setFromLocationId(999L);
        stubDirectPicking(data, false);

        assertThrows(
                BusinessException.class,
                () -> handler.validate(
                        context,
                        data.task(),
                        List.of(data.line()),
                        List.of(data.execution())
                )
        );
    }

    @Test
    void rejectsPickingWhenMobileScansAnotherLotThanPlanned() {
        PickingValidationData data = directPicking(
                new BigDecimal("2"),
                new BigDecimal("5"),
                1L,
                3L
        );
        data.line().setLotId(999L);
        stubDirectPicking(data, false);

        assertThrows(
                BusinessException.class,
                () -> handler.validate(
                        context,
                        data.task(),
                        List.of(data.line()),
                        List.of(data.execution())
                )
        );
    }

    @Test
    void rejectsPickingAboveRemainingGoodsIssueQuantity() {
        PickingValidationData data = directPicking(
                new BigDecimal("3"),
                new BigDecimal("2"),
                1L,
                3L
        );
        stubDirectPicking(data, false);

        assertThrows(
                BusinessException.class,
                () -> handler.validate(
                        context,
                        data.task(),
                        List.of(data.line()),
                        List.of(data.execution())
                )
        );
    }

    @Test
    void rejectsPreviouslyUsedIdempotencyKey() {
        PickingValidationData data = directPicking(
                new BigDecimal("2"),
                new BigDecimal("5"),
                1L,
                3L
        );
        stubDirectPicking(data, true);

        assertThrows(
                BusinessException.class,
                () -> handler.validate(
                        context,
                        data.task(),
                        List.of(data.line()),
                        List.of(data.execution())
                )
        );
    }

    @Test
    void rejectsDuplicateSerialInsideOnePickingRequest() {
        PickingValidationData data = directPicking(
                new BigDecimal("2"),
                new BigDecimal("5"),
                1L,
                3L
        );
        data.execution().setSerialNumbers(List.of("SERIAL-001", " SERIAL-001 "));
        stubDirectPicking(data, false);

        assertThrows(
                BusinessException.class,
                () -> handler.validate(
                        context,
                        data.task(),
                        List.of(data.line()),
                        List.of(data.execution())
                )
        );
    }

    @Test
    void rejectsSerialAlreadyUsedByActivePickingExecution() {
        PickingValidationData data = directPicking(
                new BigDecimal("1"),
                new BigDecimal("5"),
                1L,
                3L
        );
        data.execution().setSerialNumbers(List.of("SERIAL-001"));
        stubDirectPicking(data, false);

        when(executionCodeRepo
                .existsByCompanyIdAndCodeTypeAndCodeInAndStateIn(
                        1L,
                        ApplicationConstants.PickingExecutionCodeType.SERIAL.getCode(),
                        Set.of("SERIAL-001"),
                        Set.of(
                                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                                ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                        )
                )).thenReturn(true);

        assertThrows(
                BusinessException.class,
                () -> handler.validate(
                        context,
                        data.task(),
                        List.of(data.line()),
                        List.of(data.execution())
                )
        );
    }

    @Test
    void rejectsTwoExecutionDeltasForTheSameTaskLineInOneRequest() {
        PickingValidationData data = directPicking(
                new BigDecimal("1"),
                new BigDecimal("5"),
                1L,
                3L
        );
        WmsTaskExecutionDTO duplicate = WmsTaskExecutionDTO.builder()
                .taskLineId(data.execution().getTaskLineId())
                .actualLocationCode("LOC-01")
                .actualLotCode("LOT-01")
                .actualQuantity(BigDecimal.ONE)
                .idempotencyKey("PDA-002")
                .build();

        assertThrows(
                BusinessException.class,
                () -> handler.validate(
                        context,
                        data.task(),
                        List.of(data.line()),
                        List.of(data.execution(), duplicate)
                )
        );
    }

    @Test
    void officialConfirmedQuantityDoesNotConsumePhysicalSourceBalance() {
        PickingValidationData data = directPicking(new BigDecimal("5"), new BigDecimal("5"), 1L, 3L);
        data.lot().setAvailable(new BigDecimal("10"));
        stubDirectPicking(data, false);
        when(pickingExecutionRepo.streamAllByCompanyIdAndLotIdInAndStateIn(anyLong(), anyCollection(), anySet()))
                .thenReturn(Stream.of(WmsPickingExecution.builder()
                        .siteId(2L).warehouseId(3L).sourceLocationId(4L).itemId(1L).lotId(5L)
                        .stockSource(PickingStockSource.OFFICIAL_STOCK).locationMode("CONFIRM_ONLY")
                        .quantity(new BigDecimal("2")).issuedQuantity(BigDecimal.ZERO).build()));
        assertDoesNotThrow(() -> handler.validate(context, data.task(), List.of(data.line()), List.of(data.execution())));
    }

    @Test
    void officialExecutionRequiresScannedSourceLocation() {
        PickingValidationData data = directPicking(BigDecimal.ONE, BigDecimal.ONE, 1L, 3L);
        data.line().setStockSource(PickingStockSource.OFFICIAL_STOCK);
        data.execution().setActualLocationCode(null);

        BusinessException error = assertThrows(BusinessException.class, () -> handler.validateLineCustom(
                context, data.task(), data.line(), data.execution(), Map.of()));

        assertEquals(ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_from_location_id.getCode(),
                error.getCode());
        verifyNoInteractions(movementService, pickingExecutionRepo, lotTransactionService);
    }

    @Test
    void executionAggregatesSamePhysicalKeyLikePlanningDoes() {
        PickingValidationData data = directPicking(new BigDecimal("5"), new BigDecimal("5"), 1L, 3L);
        stubDirectPicking(data, false);
        when(itemLocationRepo.streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                anyLong(), anySet(), anySet(), anySet(), anySet())).thenReturn(Stream.of(
                        ItemLocation.builder()
                                .siteId(2L).warehouseId(3L).locationId(4L).itemId(1L).lotId(5L)
                                .onHand(new BigDecimal("2")).build(),
                        ItemLocation.builder()
                                .siteId(2L).warehouseId(3L).locationId(4L).itemId(1L).lotId(5L)
                                .onHand(new BigDecimal("3")).build()));
        assertDoesNotThrow(() -> handler.validate(context, data.task(), List.of(data.line()), List.of(data.execution())));
    }

    private PickingValidationData directPicking(
            BigDecimal executionQuantity,
            BigDecimal transactionQuantity,
            Long lotItemId,
            Long locationWarehouseId
    ) {
        WmsTask task = WmsTask.builder()
                .id(20L)
                .companyId(1L)
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .build();
        WmsTaskLine line = WmsTaskLine.builder()
                .id(30L)
                .companyId(1L)
                .taskId(20L)
                .itemId(1L)
                .siteId(2L)
                .warehouseId(3L)
                .fromLocationId(4L)
                .lotId(5L)
                .refId(101L)
                .refType(ApplicationConstants.WmsRefType.GI.getCode())
                .refHeaderCode("GI-001")
                .quantity(new BigDecimal("5"))
                .executedQuantity(BigDecimal.ZERO)
                .unit("EA")
                .build();
        WmsTaskExecutionDTO execution = WmsTaskExecutionDTO.builder()
                .taskLineId(30L)
                .actualLocationCode("LOC-01")
                .actualLotCode("LOT-01")
                .actualQuantity(executionQuantity)
                .idempotencyKey("PDA-001")
                .build();
        WarehouseDTO warehouse = WarehouseDTO.builder()
                .id(3L)
                .siteId(2L)
                .build();
        SiteDTO site = SiteDTO.builder()
                .id(2L)
                .isLocation(true)
                .build();
        WarehouseLocationDTO location = WarehouseLocationDTO.builder().status(ApplicationConstants.STATUS_ACTIVE)
                .id(4L)
                .warehouseId(locationWarehouseId)
                .code("LOC-01")
                .isLeaf(true)
                .build();
        LotMaster lot = LotMaster.builder()
                .id(5L)
                .code("LOT-01")
                .itemId(lotItemId)
                .siteId(2L)
                .warehouseId(3L)
                .locationId(4L)
                .status(ApplicationConstants.STATUS_ACTIVE).available(new BigDecimal("5"))
                .build();
        ItemLocation stock = ItemLocation.builder()
                .id(6L)
                .companyId(1L)
                .itemId(1L)
                .siteId(2L)
                .warehouseId(3L)
                .locationId(4L)
                .lotId(5L)
                .onHand(new BigDecimal("5"))
                .build();
        InvTransaction transaction = InvTransaction.builder()
                .id(101L)
                .companyId(1L)
                .invHeaderId(10L)
                .itemId(1L)
                .siteId(2L)
                .warehouseId(3L)
                .quantity(transactionQuantity)
                .build();
        InvHeader header = InvHeader.builder()
                .id(10L)
                .companyId(1L)
                .transaction(ApplicationConstants.TransactionType.GI.getValue())
                .requestSourceType(ApplicationConstants.InventoryRequestSource.DIRECT.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .build();
        header.markWmsGiExecutionState(InvHeader.WMS_GI_RELEASED);

        return new PickingValidationData(
                task,
                line,
                execution,
                warehouse,
                site,
                location,
                lot,
                stock,
                transaction,
                header
        );
    }

    private void stubDirectPicking(
            PickingValidationData data,
            boolean idempotencyExists
    ) {
        lenient().when(configService.getWmsConfig(context)).thenReturn(
                TenantWmsConfig.builder()
                        .pickingLocationMode(
                                ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode()
                        )
                        .build()
        );
        lenient().when(mdCatalog.warehousesByIds(context, Set.of(3L)))
                .thenReturn(Stream.of(data.warehouse()).collect(Collectors.toMap(WarehouseDTO::getId, Function.identity(), (first, second) -> first)));
        lenient().when(mdCatalog.sitesByIds(context, Set.of(2L)))
                .thenReturn(Stream.of(data.site()).collect(Collectors.toMap(SiteDTO::getId, Function.identity(), (first, second) -> first)));
        lenient().when(mdCatalog.physicalLocationsByCodes(any(),
                anySet()
        )).thenAnswer(ignored -> Stream.of(data.location()).collect(Collectors.toMap(WarehouseLocationDTO::getCode, Function.identity(), (first, second) -> first)));
        lenient().when(invTransactionRepo.streamAllByCompanyIdAndIdIn(
                1L,
                Set.of(101L)
        )).thenReturn(Stream.of(data.transaction()));
        lenient().when(invHeaderRepo.findByCompanyIdAndIdIn(1L, Set.of(10L)))
                .thenReturn(Stream.of(data.header()));
        lenient().when(pickingExecutionRepo.existsByCompanyIdAndIdempotencyKeyIn(
                anyLong(),
                anyCollection()
        )).thenReturn(idempotencyExists);
        lenient().when(lotMasterRepo.findByCompanyIdAndCodeIn(
                1L,
                Set.of("LOT-01")
        )).thenReturn(Stream.of(data.lot()));
        lenient().when(itemLocationRepo
                .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                        anyLong(),
                        anySet(),
                        anySet(),
                        anySet(),
                        anySet()
                )).thenReturn(Stream.of(data.stock()));
        lenient().when(pickingExecutionRepo.streamAllByCompanyIdAndLotIdInAndStateIn(
                anyLong(),
                anyCollection(),
                anySet()
        )).thenReturn(Stream.empty());
        lenient().when(pickingExecutionRepo
                .streamAllByCompanyIdAndInvTransactionIdInAndStateIn(
                        anyLong(),
                        anyCollection(),
                        anySet()
                )).thenReturn(Stream.empty());
        lenient().when(fulfillmentRepo.streamAllByCompanyIdAndInvTransactionIdIn(
                anyLong(),
                anyCollection()
        )).thenReturn(Stream.empty());
    }

    private record PickingValidationData(
            WmsTask task,
            WmsTaskLine line,
            WmsTaskExecutionDTO execution,
            WarehouseDTO warehouse,
            SiteDTO site,
            WarehouseLocationDTO location,
            LotMaster lot,
            ItemLocation stock,
            InvTransaction transaction,
            InvHeader header
    ) {
    }
}
