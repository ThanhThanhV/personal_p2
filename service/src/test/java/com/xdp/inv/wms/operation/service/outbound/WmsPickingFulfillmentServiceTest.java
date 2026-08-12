package com.xdp.inv.wms.operation.service.outbound;

import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class WmsPickingFulfillmentServiceTest {

    @Mock private WmsRequestFulfillmentRepo fulfillmentRepo;
    @Mock private WmsRequestLineRepo requestLineRepo;
    @Mock private ItemWarehouseAllocationRepo allocationRepo;
    @Mock private WmsTaskLineRepo taskLineRepo;

    private WmsPickingFulfillmentService service;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        service = new WmsPickingFulfillmentService(
                fulfillmentRepo, requestLineRepo, allocationRepo, taskLineRepo);
        context = RequestContext.of(1L, "picker");
    }

    @Test
    void ignoresNonPickingTaskWithoutTouchingFulfillmentData() {
        WmsTask task = WmsTask.builder()
                .taskType(ApplicationConstants.WmsTaskType.PUT_AWAY.getCode())
                .build();

        assertDoesNotThrow(() -> service.synchronize(context, task, List.of(line())));

        verifyNoInteractions(fulfillmentRepo, requestLineRepo, allocationRepo, taskLineRepo);
    }

    @Test
    void ignoresPickingTaskWithNoLines() {
        WmsTask task = WmsTask.builder()
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .build();

        assertDoesNotThrow(() -> service.synchronize(context, task, List.of()));

        verifyNoInteractions(fulfillmentRepo, requestLineRepo, allocationRepo, taskLineRepo);
    }

    @Test
    void rejectsReqGiLineWithoutPersistedTaskOrRequestLineReference() {
        WmsTask task = WmsTask.builder()
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .build();
        WmsTaskLine invalid = line();
        invalid.setRefType(ApplicationConstants.WmsRefType.REQ_GI.getCode());

        assertThrows(BusinessException.class, () -> service.synchronize(context, task, List.of(invalid)));

        verifyNoInteractions(fulfillmentRepo, requestLineRepo, allocationRepo, taskLineRepo);
    }

    private WmsTaskLine line() {
        return WmsTaskLine.builder().quantity(BigDecimal.ONE).build();
    }
}