package com.xdp.inv.wms.operation.service.execution;

import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.service.ItemService;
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
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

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
            null
    );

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
    @org.junit.jupiter.params.provider.CsvSource({
            "PUT_AWAY,0,item,6403", "PICKING,0,item,6403", "TRANSFER,0,item,6403",
            "PUT_AWAY,1,service,6413", "PICKING,1,service,6413", "TRANSFER,1,service,6413",
            "PUT_AWAY,1,asset,6413", "PICKING,1,asset,6413", "TRANSFER,1,asset,6413"})
    void invalidItemStopsExecutionBeforeHandlerOrStockChanges(String type, int status, String itemType, String code) {
        var context = RequestContext.of(137L, "tester");
        var taskRepo = mock(WmsTaskRepo.class);
        var lineRepo = mock(WmsTaskLineRepo.class);
        var configService = mock(WmsConfigService.class);
        var handler = mock(WmsTaskProcessSaveHandler.class);
        var itemService = mock(ItemService.class);
        var itemRepo = mock(ItemRepo.class);
        ReflectionTestUtils.setField(itemService, "itemRepo", itemRepo);
        doCallRealMethod().when(itemService).validateActiveItems(context, Set.of(6L));
        when(itemRepo.findItemDTOByIds(137L, Set.of(6L))).thenAnswer(call ->
                Stream.of(ItemDTO.builder().id(6L).code("ITEM-6").status(status).itemType(itemType).build()));
        var config = new TenantWmsConfig();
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
        var executionService = new WmsTaskExecutionService(taskRepo, lineRepo, null, null, configService,
                null, List.of(handler), itemService);

        var error = assertThrows(BusinessException.class,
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
}
