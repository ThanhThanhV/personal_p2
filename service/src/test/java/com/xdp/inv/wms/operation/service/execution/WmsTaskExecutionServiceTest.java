package com.xdp.inv.wms.operation.service.execution;

import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.LotExpiryValidationService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.handler.process_save.WmsTaskProcessSaveHandler;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class WmsTaskExecutionServiceTest {

    private final WmsTaskExecutionService service = new WmsTaskExecutionService(
            null,
            null,
            null,
            null,
            null,
            null,
            List.of(),
            null, mock(LotExpiryValidationService.class));

    @Test
    void keepsPersistedPutAwayTargetWhenExecutionHasNoLocationCode() {
        WmsTask task = putAwayTask();
        WmsTaskLine line = WmsTaskLine.builder().toLocationId(50L).build();
        WmsTaskExecutionDTO execution = WmsTaskExecutionDTO.builder()
                .actualQuantity(BigDecimal.ONE)
                .build();

        assertDoesNotThrow(() -> ReflectionTestUtils.invokeMethod(
                service,
                "applyReferences",
                task,
                line,
                execution,
                Map.of(),
                Map.of()
        ));
        assertEquals(50L, line.getToLocationId());
    }

    @Test
    void appliesPutAwayTargetFromToLocationCode() {
        WmsTask task = putAwayTask();
        WmsTaskLine line = WmsTaskLine.builder().build();
        WmsTaskExecutionDTO execution = WmsTaskExecutionDTO.builder()
                .toLocationCode("TARGET")
                .actualQuantity(BigDecimal.ONE)
                .build();
        WarehouseLocation target = WarehouseLocation.builder()
                .id(50L)
                .code("TARGET")
                .build();

        ReflectionTestUtils.invokeMethod(
                service,
                "applyReferences",
                task,
                line,
                execution,
                Map.of("TARGET", target),
                Map.of()
        );

        assertEquals(50L, line.getToLocationId());
    }

    @ParameterizedTest
    @CsvSource({
            "PUT_AWAY,0,item,6403", "PICKING,0,item,6403", "TRANSFER,0,item,6403",
            "PUT_AWAY,1,service,6413", "PICKING,1,service,6413", "TRANSFER,1,service,6413",
            "PUT_AWAY,1,asset,6413", "PICKING,1,asset,6413", "TRANSFER,1,asset,6413"})
    void invalidItemStopsExecutionBeforeHandlerOrStockChanges(String type, int status, String itemType, String code) {
        RequestContext context = RequestContext.of(137L, "tester");
        WmsTaskRepo taskRepo = mock(WmsTaskRepo.class);
        WmsTaskLineRepo lineRepo = mock(WmsTaskLineRepo.class);
        WmsConfigService configService = mock(WmsConfigService.class);
        WmsTaskProcessSaveHandler handler = mock(WmsTaskProcessSaveHandler.class);
        ItemService itemService = mock(ItemService.class);
        ItemRepo itemRepo = mock(ItemRepo.class);
        ReflectionTestUtils.setField(itemService, "itemRepo", itemRepo);
        doCallRealMethod().when(itemService).validateActiveItems(context, Set.of(6L));
        when(itemRepo.findItemDTOByIds(137L, Set.of(6L))).thenAnswer(call ->
                Stream.of(ItemDTO.builder().id(6L).code("ITEM-6").status(status).itemType(itemType).build()));
                TenantWmsConfig config = new TenantWmsConfig();
                config.setEnableWarehouseLogistics(true);
        when(configService.getWmsConfig(context)).thenReturn(config);
        WmsTask task = WmsTask.builder().id(20L).taskType(type).status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode()).build();
        List<WmsTaskLine> lines = List.of(WmsTaskLine.builder().id(30L).itemId(6L).build());
        List<WmsTaskExecutionDTO> executions = List.of(WmsTaskExecutionDTO.builder().taskLineId(30L)
                .actualQuantity(BigDecimal.ONE).build());
        when(taskRepo.findFirstByCompanyIdAndId(137L, 20L)).thenReturn(Optional.of(task));
        when(lineRepo.findByCompanyIdAndTaskId(137L, 20L)).thenReturn(lines);
        when(handler.supports(task)).thenReturn(true);
        when(handler.normalizeExecutions(context, task, lines, executions)).thenReturn(executions);
        WmsTaskExecutionService executionService = new WmsTaskExecutionService(taskRepo, lineRepo, null, null,
                configService,
                null, List.of(handler), itemService, mock(LotExpiryValidationService.class));

        BusinessException error = assertThrows(BusinessException.class,
                () -> executionService.execute(context, 20L, executions));
        assertEquals(code, error.getCode());
        verify(handler, never()).validate(
                any(), any(),
                any(), any());
        verify(handler, never()).preProcess(
                any(), any(),
                any(), any());
        verify(taskRepo, never()).save(any());
        verify(lineRepo, never()).saveAll(any());
    }

    private WmsTask putAwayTask() {
        return WmsTask.builder()
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .build();
    }

    @Test
    void expiredActualScanLotIsRejectedBeforeExecutionAndMovementAreSaved() {
        RequestContext context = mock(RequestContext.class);
        Instant now = Instant.parse("2026-10-31T17:00:00Z");
        when(context.getCompanyId()).thenReturn(137L);
        when(context.getRequestTime()).thenReturn(now);
        WmsTaskRepo taskRepo = mock(WmsTaskRepo.class);
        WmsTaskLineRepo linesRepo = mock(WmsTaskLineRepo.class);
        LotMasterRepo lotRepo = mock(LotMasterRepo.class);
        WmsConfigService configService = mock(WmsConfigService.class);
        WmsTaskProcessSaveHandler handler = mock(WmsTaskProcessSaveHandler.class);
        TenantWmsConfig config = new TenantWmsConfig();
        config.setEnableWarehouseLogistics(true);
        when(configService.getWmsConfig(context)).thenReturn(config);
        WmsTask task = WmsTask.builder().id(20L).taskType("PICKING").status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode()).build();
        WmsTaskLine line = WmsTaskLine.builder().id(30L).itemId(6L).lotId(60L).quantity(BigDecimal.TEN)
                .executedQuantity(BigDecimal.ZERO).build();
        WmsTaskExecutionDTO execution = WmsTaskExecutionDTO.builder().taskLineId(30L).actualLotCode("LOT-SCAN")
                .actualQuantity(BigDecimal.ONE).build();
        when(taskRepo.findFirstByCompanyIdAndId(137L, 20L)).thenReturn(Optional.of(task));
        when(linesRepo.findByCompanyIdAndTaskId(137L, 20L)).thenReturn(List.of(line));
        when(handler.supports(task)).thenReturn(true);
        when(handler.normalizeExecutions(context, task, List.of(line), List.of(execution)))
                .thenReturn(List.of(execution));
        when(lotRepo.findByCompanyIdAndCodeIn(137L, Set.of("LOT-SCAN"))).thenAnswer(call -> Stream.of(
                LotMaster.builder().id(70L).code("LOT-SCAN").expiredDate(now).build()));
        when(lotRepo.getLotMasterDTOsByIds(137L, Set.of(70L), 1)).thenAnswer(call -> Stream.of(
                LotMasterDTO.builder().id(70L).code("LOT-SCAN").expiredDate(now).build()));
        LotExpiryValidationService expiry = new LotExpiryValidationService(lotRepo,
                mock(RedisLockService.class));
        WmsTaskExecutionService service = new WmsTaskExecutionService(taskRepo, linesRepo, null, lotRepo, configService,
                null,
                List.of(handler), mock(ItemService.class), expiry);
        assertThrows(BusinessException.class, () -> service.execute(context, 20L, List.of(execution)));
        verify(lotRepo).getLotMasterDTOsByIds(137L, Set.of(70L), 1);
        verify(linesRepo, never()).saveAll(any());
        verify(taskRepo, never()).save(any());
        verify(handler, never()).postProcess(any(), any(), any());
    }
}
