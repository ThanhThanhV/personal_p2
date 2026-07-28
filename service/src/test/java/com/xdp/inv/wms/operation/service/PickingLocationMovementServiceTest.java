package com.xdp.inv.wms.operation.service;

import com.xdp.inv.handler.sync_calculation.common.ItemLocationCalculationProcessor;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsPickingExecutionCode;
import com.xdp.inv.wms.operation.model.WmsPickingIssueLink;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionCodeRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingIssueLinkRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class PickingLocationMovementServiceTest {

    @Mock
    private WmsPickingExecutionRepo executionRepo;

    @Mock
    private WmsPickingExecutionCodeRepo executionCodeRepo;

    @Mock
    private WmsPickingIssueLinkRepo issueLinkRepo;

    @Mock
    private ItemLocationCalculationProcessor processor;

    private PickingLocationMovementService service;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        service = new PickingLocationMovementService(
                executionRepo,
                executionCodeRepo,
                issueLinkRepo,
                processor
        );
        context = RequestContext.of(1L, "tester");
    }

    @Test
    void dispatchesFromStagingAndMarksExecutionIssued() {
        WmsPickingExecution execution = execution(
                ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode(),
                10L,
                20L
        );
        when(executionRepo.streamAllByCompanyIdAndInvHeaderIdAndStateIn(
                anyLong(), anyLong(), anySet()
        )).thenReturn(Stream.of(execution));
        WmsPickingExecutionCode executionCode = executionCode();
        when(executionCodeRepo.streamAllByCompanyIdAndExecutionIdIn(
                anyLong(), anySet()
        )).thenReturn(Stream.of(executionCode));

        service.dispatch(context, 100L, "GI-001");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WmsTaskLine>> lineCaptor = ArgumentCaptor.forClass(List.class);
        verify(processor).decreaseTaskLocationStock(
                any(RequestContext.class),
                any(WmsTask.class),
                lineCaptor.capture()
        );

        WmsTaskLine dispatchLine = lineCaptor.getValue().getFirst();
        assertEquals(20L, dispatchLine.getFromLocationId());
        assertEquals("GI-001", dispatchLine.getRefHeaderCode());
        assertEquals(BigDecimal.TEN, dispatchLine.getExecutedQuantity());
        assertEquals(BigDecimal.TEN, execution.getIssuedQuantity());
        assertEquals(ApplicationConstants.WmsFulfillmentState.ISSUED.name(), execution.getState());
        assertEquals(ApplicationConstants.WmsFulfillmentState.ISSUED.name(), executionCode.getState());
        verify(executionRepo).saveAll(List.of(execution));
        verify(executionCodeRepo).saveAll(List.of(executionCode));
    }

    @Test
    void putBackMovesOnlyStagingExecutionToOriginalSource() {
        WmsPickingExecution staging = execution(
                ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode(),
                10L,
                20L
        );
        WmsPickingExecution confirmOnly = execution(
                ApplicationConstants.PickingLocationMode.CONFIRM_ONLY.getCode(),
                30L,
                null
        );
        when(executionRepo.streamAllByCompanyIdAndInvHeaderIdAndStateIn(
                anyLong(), anyLong(), anySet()
        )).thenReturn(Stream.of(staging, confirmOnly));
        WmsPickingExecutionCode executionCode = executionCode();
        when(executionCodeRepo.streamAllByCompanyIdAndExecutionIdIn(
                anyLong(), anySet()
        )).thenReturn(Stream.of(executionCode));

        service.putBack(context, 100L, "GI-001");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WmsTaskLine>> lineCaptor = ArgumentCaptor.forClass(List.class);
        verify(processor).processTaskLocationStock(
                any(RequestContext.class),
                any(WmsTask.class),
                lineCaptor.capture()
        );

        assertEquals(1, lineCaptor.getValue().size());
        assertEquals(20L, lineCaptor.getValue().getFirst().getFromLocationId());
        assertEquals(10L, lineCaptor.getValue().getFirst().getToLocationId());
        assertEquals(ApplicationConstants.WmsFulfillmentState.CANCELLED.name(), staging.getState());
        assertEquals(ApplicationConstants.WmsFulfillmentState.CANCELLED.name(), confirmOnly.getState());
        assertEquals(ApplicationConstants.WmsFulfillmentState.CANCELLED.name(), executionCode.getState());
    }

    @Test
    void dispatchesRequestPickingWithGiReferencesAndTracksPartialIssue() {
        WmsPickingExecution execution = execution(
                ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode(),
                10L,
                20L
        );
        execution.setInvHeaderId(null);
        execution.setInvTransactionId(null);
        WmsPickingIssueLink link = WmsPickingIssueLink.builder()
                .id(60L)
                .companyId(1L)
                .pickingExecutionId(execution.getId())
                .invHeaderId(100L)
                .invTransactionId(104L)
                .quantity(new BigDecimal("4"))
                .status(ApplicationConstants.STATUS_ACTIVE)
                .build();
        WmsPickingExecutionCode executionCode = executionCode();

        when(executionRepo.streamAllByCompanyIdAndInvHeaderIdAndStateIn(
                anyLong(), anyLong(), anySet()
        )).thenReturn(Stream.empty());
        when(issueLinkRepo.streamAllByCompanyIdAndInvHeaderId(1L, 100L))
                .thenReturn(Stream.of(link));
        when(executionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(execution.getId())))
                .thenReturn(Stream.of(execution));
        when(executionCodeRepo.streamAllByCompanyIdAndExecutionIdIn(
                1L, Set.of(execution.getId())
        )).thenReturn(Stream.of(executionCode));

        service.dispatch(context, 100L, "GI-REQ-001");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<WmsTaskLine>> lineCaptor = ArgumentCaptor.forClass(List.class);
        verify(processor).decreaseTaskLocationStock(
                any(RequestContext.class),
                any(WmsTask.class),
                lineCaptor.capture()
        );
        WmsTaskLine line = lineCaptor.getValue().getFirst();
        assertEquals(104L, line.getRefId());
        assertEquals("GI-REQ-001", line.getRefHeaderCode());
        assertEquals(ApplicationConstants.WmsRefType.GI.getCode(), line.getRefType());
        assertEquals(new BigDecimal("4"), line.getExecutedQuantity());
        assertEquals(new BigDecimal("4"), execution.getIssuedQuantity());
        assertEquals(ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name(), execution.getState());
        assertEquals(ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name(), executionCode.getState());
        verify(executionRepo).saveAll(List.of(execution));
    }

    private WmsPickingExecution execution(
            String locationMode,
            Long sourceLocationId,
            Long targetLocationId
    ) {
        return WmsPickingExecution.builder()
                .id(1L)
                .companyId(1L)
                .taskId(2L)
                .taskLineId(3L)
                .invHeaderId(100L)
                .invTransactionId(4L)
                .itemId(5L)
                .siteId(6L)
                .warehouseId(7L)
                .lotId(8L)
                .sourceLocationId(sourceLocationId)
                .targetLocationId(targetLocationId)
                .quantity(BigDecimal.TEN)
                .unit("EA")
                .locationMode(locationMode)
                .idempotencyKey("KEY-" + sourceLocationId)
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .build();
    }

    private WmsPickingExecutionCode executionCode() {
        return WmsPickingExecutionCode.builder()
                .id(50L)
                .companyId(1L)
                .executionId(1L)
                .codeType(ApplicationConstants.PickingExecutionCodeType.SERIAL.getCode())
                .code("SERIAL-001")
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .build();
    }
}
