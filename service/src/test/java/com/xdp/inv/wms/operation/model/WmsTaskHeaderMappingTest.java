package com.xdp.inv.wms.operation.model;

import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WmsTaskHeaderMappingTest {

    @Test
    void keepsOrgAndDescriptionFromManualTaskPayload() {
        WmsTaskDTO request = WmsTaskDTO.builder()
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .orgId(100L)
                .operatorId("picker.01")
                .description("Ưu tiên giao trong ca sáng")
                .build();

        WmsTask task = WmsTask.of(RequestContext.of(1L, "tester"), request);
        WmsTaskDTO response = task.toDTO(List.of());

        assertEquals(100L, response.getOrgId());
        assertEquals("Ưu tiên giao trong ca sáng", response.getDescription());
    }

    @Test
    void generatedTaskKeepsSourceDescription() {
        WmsTask task = WmsTask.of(
                RequestContext.of(1L, "tester"),
                "TSK-PICK-GI-001",
                ApplicationConstants.WmsTaskType.PICKING,
                100L,
                "Giao đơn ưu tiên"
        );

        assertEquals(100L, task.getOrgId());
        assertEquals("Giao đơn ưu tiên", task.getDescription());
    }
}
