package com.xdp.inv.wms.operation.handler.process_save;

import java.util.function.Function;
import java.util.stream.Collectors;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.*;
import com.xdp.inv.wms.operation.repository.*;
import com.xdp.inv.wms.operation.service.outbound.*;
import com.xdp.inv.wms.operation.service.execution.WmsTaskExecutionService;
import com.xdp.inv.wms.operation.service.query.WmsTaskQueryService;
import com.xdp.inv.service.LotExpiryValidationService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.request.model.*;
import com.xdp.inv.wms.request.repository.*;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class WmsOfficialPickingExecutionTest {
    @Mock
    InvHeaderRepo invHeaderRepo;
    @Mock
    InvTransactionRepo invTransactionRepo;
    @Mock
    WmsRequestFulfillmentRepo fulfillmentRepo;
    @Mock
    WmsRequestHeaderRepo requestHeaderRepo;
    @Mock
    LotMasterRepo lotRepo;
    @Mock
    ItemLocationRepo itemLocationRepo;
    @Mock
    WmsPickingExecutionRepo executionRepo;
    @Mock
    WmsPickingExecutionCodeRepo executionCodeRepo;
    @Mock
    WmsConfigService configService;
    @Mock
    PickingLocationMovementService movementService;
    @Mock
    PickingLotTransactionService lotTransactionService;
    @Mock
    private MdInventoryCatalog mdCatalog;
    @Mock
    WmsTaskLineRepo taskLineRepo;
    PickingTaskProcessSaveHandler handler;
    final RequestContext context = RequestContext.of(137L, "tester");
    WmsTask task;
    WmsTaskLine line;
    WmsTaskExecutionDTO execution;
    LotMaster lot;
    WarehouseLocationDTO source;
    WarehouseLocationDTO staging;

    @BeforeEach
    void setUp() {
        WmsPickingStockService stocks = new WmsPickingStockService(
                itemLocationRepo, lotRepo, mdCatalog, taskLineRepo, executionRepo);
        handler = new PickingTaskProcessSaveHandler(invHeaderRepo, invTransactionRepo, fulfillmentRepo, requestHeaderRepo,
                lotRepo, itemLocationRepo, executionRepo, executionCodeRepo, configService, movementService, lotTransactionService, stocks);
        ReflectionTestUtils.setField(handler, "mdCatalog", mdCatalog);
        task = WmsTask.builder()
                .id(200L)
                .taskType("PICKING")
                .build();
        line = WmsTaskLine.builder()
                .id(201L)
                .taskId(200L)
                .itemId(30L)
                .siteId(10L)
                .warehouseId(20L)
                .fromLocationId(60L)
                .inventoryLocationId(60L)
                .lotId(40L)
                .stockSource(PickingStockSource.OFFICIAL_STOCK)
                .requestHeaderId(100L)
                .requestAllocationId(102L)
                .inventoryStockId(103L)
                .refId(101L)
                .refType("REQ-GI")
                .quantity(BigDecimal.ONE)
                .unit("BAO")
                .build();
        execution = WmsTaskExecutionDTO.builder()
                .taskLineId(201L)
                .actualLocationCode("SOURCE")
                .actualLotCode("LOT-40")
                .actualQuantity(BigDecimal.ONE)
                .idempotencyKey("PICK-201")
                .build();
        lot = LotMaster.builder()
                .id(40L)
                .code("LOT-40")
                .companyId(137L)
                .itemId(30L)
                .siteId(10L)
                .warehouseId(20L)
                .locationId(60L)
                .available(new BigDecimal("20"))
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
        source = WarehouseLocationDTO.builder()
                .id(60L)
                .warehouseId(20L)
                .code("SOURCE")
                .isLeaf(true)
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
        staging = WarehouseLocationDTO.builder()
                .id(50L)
                .warehouseId(20L)
                .code("STAGING")
                .isLeaf(true)
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
        lenient().when(mdCatalog.physicalLocationsByCodes(eq(context), anySet()))
                .thenAnswer(invocation -> {
                    Set<String> codes = invocation.getArgument(1);
                    return Stream.of(source, staging)
                            .filter(location -> codes.contains(location.getCode())).collect(Collectors.toMap(WarehouseLocationDTO::getCode, Function.identity(), (first, second) -> first));
                });
        lenient().when(mdCatalog.locationsByIds(context, Set.of(60L)))
                .thenAnswer(ignored -> Stream.of(source).collect(Collectors.toMap(WarehouseLocationDTO::getId, Function.identity(), (first, second) -> first)));
        lenient().when(mdCatalog.warehousesByIds(context, Set.of(20L)))
                .thenAnswer(ignored -> Stream.of(WarehouseDTO.builder().id(20L).siteId(10L).build()).collect(Collectors.toMap(WarehouseDTO::getId, Function.identity(), (first, second) -> first)));
        lenient().when(mdCatalog.sitesByIds(context, Set.of(10L)))
                .thenAnswer(ignored -> Stream.of(SiteDTO.builder().id(10L).isLocation(true).build()).collect(Collectors.toMap(SiteDTO::getId, Function.identity(), (first, second) -> first)));
        lenient().when(lotRepo.findByCompanyIdAndCodeIn(eq(137L), anySet())).thenAnswer(i -> Stream.of(lot));
        lenient().when(lotRepo.streamPickingLots(137L, Set.of(10L), Set.of(20L), Set.of(30L))).thenAnswer(i -> Stream.of(lot));
        lenient().when(requestHeaderRepo.streamAllByCompanyIdAndIdIn(137L, Set.of(100L)))
                .thenAnswer(i -> Stream.of(WmsRequestHeader.builder()
                        .id(100L)
                        .type("REQ-GI")
                        .status(ApplicationConstants.STATUS_APPROVED)
                        .state("IN_PROGRESS")
                        .build()));
        lenient().when(fulfillmentRepo.streamAllByCompanyIdAndTaskLineIdIn(137L, Set.of(201L)))
                .thenAnswer(i -> Stream.of(WmsRequestFulfillment.builder()
                        .taskLineId(201L)
                        .documentType("PICKING")
                        .state("PICKING_PLANNED")
                        .claimedQuantity(BigDecimal.ONE)
                        .pickedQuantity(BigDecimal.ZERO)
                        .build()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"CONFIRM_ONLY", "MOVE_TO_STAGING"})
    void validatesAndRecordsActualOfficialLotAtSourceLocation(String mode) {
        when(configService.getWmsConfig(context)).thenReturn(TenantWmsConfig.builder().pickingLocationMode(mode).build());
        if (mode.equals("MOVE_TO_STAGING")) {
            execution.setToLocationCode("STAGING");
        }
        assertDoesNotThrow(() -> handler.validate(context, task, List.of(line), List.of(execution)));
        handler.preProcess(context, task, List.of(line), List.of(execution));
        @SuppressWarnings("unchecked") ArgumentCaptor<List<WmsPickingExecution>> saved = ArgumentCaptor.forClass(List.class);
        verify(executionRepo).saveAll(saved.capture());
        WmsPickingExecution actual = saved.getValue().getFirst();
        assertEquals(40L, actual.getLotId());
        assertEquals(PickingStockSource.OFFICIAL_STOCK, actual.getStockSource());
        assertEquals(102L, actual.getRequestAllocationId());
        assertEquals(60L, actual.getSourceLocationId());
        if (mode.equals("MOVE_TO_STAGING")) {
            @SuppressWarnings("unchecked") ArgumentCaptor<List<WmsTaskLine>> movements = ArgumentCaptor.forClass(List.class);
            verify(movementService).moveToStaging(eq(context), eq(task), movements.capture());
            assertEquals(PickingStockSource.OFFICIAL_STOCK, movements.getValue().getFirst().getStockSource());
            assertEquals(50L, movements.getValue().getFirst().getToLocationId());
        } else {
            verifyNoInteractions(movementService);
        }
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void missingActualSourceCannotBeExecuted(String sourceCode) {
        execution.setActualLocationCode(sourceCode);
        BusinessException error = assertThrows(BusinessException.class,
                () -> handler.validate(context, task, List.of(line), List.of(execution)));
        assertEquals(ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_from_location_id.getCode(),
                error.getCode());
        verifyNoInteractions(executionRepo, movementService, lotTransactionService);
    }

    @Test
    void legacyLineWithoutPlannedSourceCannotBeExecuted() {
        line.setFromLocationId(null);
        BusinessException error = assertThrows(BusinessException.class,
                () -> handler.validate(context, task, List.of(line), List.of(execution)));
        assertEquals(ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_from_location_id.getCode(),
                error.getCode());
        verifyNoInteractions(executionRepo, movementService, lotTransactionService);
    }

    @Test
    void missingActualLotCannotBeRecordedEvenForOfficialStock() {
        execution.setActualLotCode(null);
        assertThrows(BusinessException.class, () -> handler.validate(context, task, List.of(line), List.of(execution)));
        verify(executionRepo, never()).saveAll(anyList());
    }

    @Test
    void depletedOfficialLotCannotBeExecuted() {
        lot.setAvailable(BigDecimal.ZERO);
        when(configService.getWmsConfig(context)).thenReturn(TenantWmsConfig.builder().pickingLocationMode("CONFIRM_ONLY").build());
        assertThrows(BusinessException.class, () -> handler.validate(context, task, List.of(line), List.of(execution)));
        verify(executionRepo, never()).saveAll(anyList());
    }

    @ParameterizedTest
    @ValueSource(strings = {"source", "target"})
    void inactiveLocationsAreRejectedBeforeRecordingExecution(String inactive) {
        when(configService.getWmsConfig(context)).thenReturn(TenantWmsConfig.builder()
                .pickingLocationMode("MOVE_TO_STAGING").build());
        execution.setToLocationCode("STAGING");
        ("source".equals(inactive) ? source : staging).setStatus(ApplicationConstants.STATUS_INACTIVE);

        BusinessException error = assertThrows(BusinessException.class,
                () -> handler.validate(context, task, List.of(line), List.of(execution)));

        assertEquals(ApplicationConstants.ValidationCode.warehouse_location_validate_not_found.getCode(), error.getCode());
        verify(executionRepo, never()).saveAll(any());
        verifyNoInteractions(movementService);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" "})
    void confirmOnlyExecutionAcceptsNoDestinationThroughCompleteExecutionPipeline(String destination) {
        WmsTaskRepo taskRepo = mock(WmsTaskRepo.class);
        WmsTaskQueryService queryService = mock(WmsTaskQueryService.class);
        task.setStatus(ApplicationConstants.STATUS_APPROVED);
        task.setState(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode());
        execution.setToLocationCode(destination);
        when(configService.getWmsConfig(context)).thenReturn(TenantWmsConfig.builder()
                .enableWarehouseLogistics(true).pickingLocationMode("CONFIRM_ONLY").build());
        when(taskRepo.findFirstByCompanyIdAndId(137L, 200L)).thenReturn(Optional.of(task));
        when(taskRepo.save(task)).thenReturn(task);
        when(taskLineRepo.findByCompanyIdAndTaskId(137L, 200L)).thenReturn(List.of(line));
        when(lotRepo.getLotMasterDTOsByIds(137L, Set.of(40L), ApplicationConstants.STATUS_ACTIVE))
                .thenAnswer(ignored -> Stream.of(LotMasterDTO.builder()
                        .id(lot.getId()).code(lot.getCode()).expiredDate(lot.getExpiredDate()).build()));
        LotExpiryValidationService expiryValidation =
                new LotExpiryValidationService(lotRepo, mock(RedisLockService.class));
        WmsTaskExecutionService executor = new WmsTaskExecutionService(taskRepo, taskLineRepo,
                lotRepo, configService, queryService, List.of(handler), mdCatalog, expiryValidation);

        assertDoesNotThrow(() -> executor.execute(context, 200L, List.of(execution)));

        assertEquals(0, BigDecimal.ONE.compareTo(line.getExecutedQuantity()));
        assertEquals(ApplicationConstants.WmsTaskState.COMPLETED.getCode(), task.getState());
        verify(executionRepo).saveAll(anyList());
        verifyNoInteractions(movementService);
    }

    @ParameterizedTest
    @ValueSource(strings = {"unknown", "non-leaf", "wrong-warehouse"})
    void suppliedConfirmOnlyDestinationMustStillBeValid(String defect) {
        when(configService.getWmsConfig(context)).thenReturn(TenantWmsConfig.builder()
                .pickingLocationMode("CONFIRM_ONLY").build());
        execution.setToLocationCode("STAGING");
        switch (defect) {
            case "unknown" -> staging.setCode("UNKNOWN");
            case "non-leaf" -> staging.setIsLeaf(false);
            case "wrong-warehouse" -> staging.setWarehouseId(999L);
            default -> throw new IllegalArgumentException(defect);
        }

        BusinessException error = assertThrows(BusinessException.class,
                () -> handler.validate(context, task, List.of(line), List.of(execution)));

        assertEquals((switch (defect) {
            case "unknown" -> ApplicationConstants.ValidationCode.warehouse_location_validate_not_found;
            case "non-leaf" -> ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf;
            default -> ApplicationConstants.ValidationCode.warehouse_location_validate_not_belong_warehouse;
        }).getCode(), error.getCode());
        verify(executionRepo, never()).saveAll(any());
        verifyNoInteractions(movementService);
    }
}
