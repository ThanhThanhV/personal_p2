package com.xdp.inv.wms.operation.handler.process_save;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.*;
import com.xdp.inv.wms.operation.repository.*;
import com.xdp.inv.wms.operation.service.outbound.*;
import com.xdp.inv.wms.request.model.*;
import com.xdp.inv.wms.request.repository.*;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
    WarehouseLocationRepo locationRepo;
    @Mock
    WarehouseRepo warehouseRepo;
    @Mock
    SiteRepo siteRepo;
    @Mock
    ItemRepo itemRepo;
    @Mock
    WmsTaskLineRepo taskLineRepo;
    PickingTaskProcessSaveHandler handler;
    final RequestContext context = RequestContext.of(137L, "tester");
    WmsTask task;
    WmsTaskLine line;
    WmsTaskExecutionDTO execution;
    LotMaster lot;

    @BeforeEach
    void setUp() {
        var stocks = new WmsPickingStockService(itemLocationRepo, lotRepo, locationRepo, itemRepo, taskLineRepo, executionRepo);
        handler = new PickingTaskProcessSaveHandler(invHeaderRepo, invTransactionRepo, fulfillmentRepo, requestHeaderRepo,
                lotRepo, itemLocationRepo, executionRepo, executionCodeRepo, configService, movementService, lotTransactionService, stocks);
        ReflectionTestUtils.setField(handler, "warehouseLocationRepo", locationRepo);
        ReflectionTestUtils.setField(handler, "warehouseRepo", warehouseRepo);
        ReflectionTestUtils.setField(handler, "siteRepo", siteRepo);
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
                .available(new BigDecimal("20"))
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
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
    void validatesAndRecordsActualOfficialLotEvenWithoutSourceLocation(String mode) {
        when(configService.getWmsConfig(context)).thenReturn(TenantWmsConfig.builder().pickingLocationMode(mode).build());
        if (mode.equals("MOVE_TO_STAGING")) {
            execution.setToLocationCode("STAGING");
            when(locationRepo.findByCompanyIdAndCodeIn(eq(137L), anySet())).thenAnswer(i -> Stream.of(WarehouseLocation.builder()
                    .id(50L).warehouseId(20L).code("STAGING").isLeaf(true).build()));
        }
        assertDoesNotThrow(() -> handler.validate(context, task, List.of(line), List.of(execution)));
        handler.preProcess(context, task, List.of(line), List.of(execution));
        @SuppressWarnings("unchecked") ArgumentCaptor<List<WmsPickingExecution>> saved = ArgumentCaptor.forClass(List.class);
        verify(executionRepo).saveAll(saved.capture());
        WmsPickingExecution actual = saved.getValue().getFirst();
        assertEquals(40L, actual.getLotId());
        assertEquals(PickingStockSource.OFFICIAL_STOCK, actual.getStockSource());
        assertEquals(102L, actual.getRequestAllocationId());
        assertNull(actual.getSourceLocationId());
        if (mode.equals("MOVE_TO_STAGING")) {
            @SuppressWarnings("unchecked") ArgumentCaptor<List<WmsTaskLine>> movements = ArgumentCaptor.forClass(List.class);
            verify(movementService).moveToStaging(eq(context), eq(task), movements.capture());
            assertEquals(PickingStockSource.OFFICIAL_STOCK, movements.getValue().getFirst().getStockSource());
            assertEquals(50L, movements.getValue().getFirst().getToLocationId());
        } else {
            verifyNoInteractions(movementService);
        }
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
}
