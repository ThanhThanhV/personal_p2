package com.xdp.inv.wms.operation.service.execution;

import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.wms.operation.dto.WmsTaskExecutionDTO;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;

class WmsTaskExecutionServiceTest {

    private final WmsTaskExecutionService service = new WmsTaskExecutionService(
            null,
            null,
            null,
            null,
            null,
            null,
            List.of()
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

    private WmsTask putAwayTask() {
        return WmsTask.builder()
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .build();
    }
}
