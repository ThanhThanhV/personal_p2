package com.xdp.inv.wms.operation.service.outbound;

import com.xdp.inv.handler.sync_calculation.common.ItemLocationCalculationProcessor;
import com.xdp.inv.service.LotExpiryValidationService;
import com.xdp.inv.service.RedisLockService.LockKeyBuilder;
import jakarta.persistence.EntityManager;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsPickingExecutionCode;
import com.xdp.inv.wms.operation.model.WmsPickingIssueLink;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionCodeRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingIssueLinkRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.Mock;
import org.mockito.Mockito;

import java.math.BigDecimal;
import java.util.List;
import java.util.ArrayList;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.assertj.core.api.Assertions.assertThat;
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
    @Mock
    private EntityManager entityManager;

    @Mock
    private LotExpiryValidationService expiryValidation;

    private PickingLocationMovementService service;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        service = new PickingLocationMovementService(
                executionRepo,
                executionCodeRepo,
                issueLinkRepo,
                processor,
                expiryValidation,
                entityManager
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
    void dispatchesRequestPickingWithGiReferencesWithoutCompletingLedgerTwice() {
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

        when(executionRepo.streamAllByCompanyIdAndInvHeaderIdAndStateIn(
                anyLong(), anyLong(), anySet()
        )).thenReturn(Stream.empty());
        when(issueLinkRepo.streamAllByCompanyIdAndInvHeaderId(1L, 100L))
                .thenReturn(Stream.of(link));
        when(executionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(execution.getId())))
                .thenReturn(Stream.of(execution));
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
        assertEquals(BigDecimal.ZERO, execution.getIssuedQuantity());
        assertEquals(ApplicationConstants.WmsFulfillmentState.PICKED.name(), execution.getState());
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

    @ParameterizedTest
    @ValueSource(strings = {"CONFIRM_ONLY", "MOVE_TO_STAGING"})
    void officialRequestDispatchOnlyDecreasesPhysicalStockWhenStaged(String mode) {
        WmsPickingExecution picked = execution(mode, null, mode.equals("MOVE_TO_STAGING") ? 20L : null);
        picked.setStockSource(PickingStockSource.OFFICIAL_STOCK);
        WmsPickingIssueLink link = WmsPickingIssueLink.builder().pickingExecutionId(picked.getId())
                .invTransactionId(104L).quantity(new BigDecimal("4")).status(ApplicationConstants.STATUS_ACTIVE)
                .build();
        when(issueLinkRepo.streamAllByCompanyIdAndInvHeaderId(1L, 100L)).thenReturn(Stream.of(link));
        when(executionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(picked.getId()))).thenReturn(Stream.of(picked));

        service.dispatch(context, 100L, "GI-REQ-001");

        verify(expiryValidation).requireUsable(context, Set.of(picked.getLotId()));
        if (mode.equals("CONFIRM_ONLY")) {
            Mockito.verifyNoInteractions(processor);
        } else {
            @SuppressWarnings("unchecked") ArgumentCaptor<List<WmsTaskLine>> lines =
                    ArgumentCaptor.forClass(List.class);
            verify(processor).decreaseTaskLocationStock(ArgumentMatchers.eq(context), any(WmsTask.class),
                    lines.capture());
            assertEquals(20L, lines.getValue().getFirst().getFromLocationId());
            assertEquals(new BigDecimal("4"), lines.getValue().getFirst().getExecutedQuantity());
        }
    }

    @ParameterizedTest
    @CsvSource({
            "false, CONFIRM_ONLY",
            "false, MOVE_TO_STAGING",
            "true, CONFIRM_ONLY",
            "true, MOVE_TO_STAGING"
    })
    void rejectsExpiredOfficialStockBeforeDispatch(boolean fromRequest, String mode) {
        WmsPickingExecution picked = execution(mode, 10L,
                "MOVE_TO_STAGING".equals(mode) ? 20L : null);
        picked.setStockSource(PickingStockSource.OFFICIAL_STOCK);
        when(executionRepo.streamAllByCompanyIdAndInvHeaderIdAndStateIn(
                anyLong(), anyLong(), anySet()))
                .thenReturn(fromRequest ? Stream.empty() : Stream.of(picked));
        if (fromRequest) {
            WmsPickingIssueLink link = WmsPickingIssueLink.builder()
                    .pickingExecutionId(picked.getId())
                    .invTransactionId(104L)
                    .quantity(new BigDecimal("4"))
                    .status(ApplicationConstants.STATUS_ACTIVE)
                    .build();
            when(issueLinkRepo.streamAllByCompanyIdAndInvHeaderId(1L, 100L))
                    .thenReturn(Stream.of(link));
            when(executionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(picked.getId())))
                    .thenReturn(Stream.of(picked));
        }
        Mockito.doThrow(new BusinessException(
                        ApplicationConstants.ValidationCode.lot_master_expiry_expired, "LOT-8"))
                .when(expiryValidation).requireUsable(context, Set.of(picked.getLotId()));

        BusinessException failure = assertThrows(BusinessException.class,
                () -> service.dispatch(context, 100L, "GI-001"));

        assertEquals(ApplicationConstants.ValidationCode.lot_master_expiry_expired.getCode(), failure.getCode());
        assertEquals(BigDecimal.ZERO, picked.getIssuedQuantity());
        assertEquals(ApplicationConstants.WmsFulfillmentState.PICKED.name(), picked.getState());
        Mockito.verifyNoInteractions(processor, executionCodeRepo);
        verify(executionRepo, Mockito.never()).saveAll(any());
    }

    @Test
    void officialStagingPutBackDoesNotCreateStockAtAnInventedSourceLocation() {
        WmsPickingExecution picked = execution("MOVE_TO_STAGING", null, 20L);
        picked.setStockSource(PickingStockSource.OFFICIAL_STOCK);
        when(executionRepo.streamAllByCompanyIdAndInvHeaderIdAndStateIn(anyLong(), anyLong(), anySet())).thenReturn(
                Stream.of(picked));

        service.putBack(context, 100L, "GI-001");

        @SuppressWarnings("unchecked") ArgumentCaptor<List<WmsTaskLine>> lines = ArgumentCaptor.forClass(List.class);
        verify(processor).decreaseTaskLocationStock(ArgumentMatchers.eq(context), any(WmsTask.class), lines.capture());
        assertEquals(20L, lines.getValue().getFirst().getFromLocationId());
        Mockito.verify(processor, Mockito.never()).processTaskLocationStock(any(), any(), any());
        assertEquals(ApplicationConstants.WmsFulfillmentState.CANCELLED.name(), picked.getState());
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

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void khoaDungLotViTriThucLayVaDongCursorChoCaGiTrucTiepVaTuRequest(boolean fromRequest) {
        List<String> closed = new ArrayList<>();
        WmsPickingExecution picked = execution("MOVE_TO_STAGING", 10L, 20L);
        picked.setTaskId(7L);
        picked.setItemId(8L);
        picked.setSiteId(2L);
        picked.setWarehouseId(3L);
        picked.setLotId(5L);
        picked.setInventoryLocationId(4L);
        picked.setRequestHeaderId(9L);
        picked.setRequestLineId(11L);
        when(executionRepo.streamAllByCompanyIdAndInvHeaderIdAndStateIn(
                1L, 100L, Set.of(ApplicationConstants.WmsFulfillmentState.PICKED.name())))
                .thenReturn((fromRequest ? Stream.<WmsPickingExecution>empty() : Stream.of(picked))
                        .onClose(() -> closed.add("direct")));
        WmsPickingIssueLink active = WmsPickingIssueLink.builder().pickingExecutionId(12L).status(1).build();
        WmsPickingIssueLink inactive = WmsPickingIssueLink.builder().pickingExecutionId(99L).status(0).build();
        when(issueLinkRepo.streamAllByCompanyIdAndInvHeaderId(1L, 100L))
                .thenReturn((fromRequest ? Stream.of(active, active, inactive) : Stream.<WmsPickingIssueLink>empty())
                        .onClose(() -> closed.add("links")));
        if (fromRequest) {
            when(executionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(12L)))
                    .thenReturn(Stream.of(picked).onClose(() -> closed.add("linked")));
        }
        assertThat(service.buildGoodsIssueExecutionLockKeys(context, 100L)).containsExactlyInAnyOrder(
                LockKeyBuilder.wmsTask(1L, 7L), LockKeyBuilder.wmsRequest(1L, 9L),
                LockKeyBuilder.wmsSourceLine(1L, "REQ-GI", 11L), LockKeyBuilder.lot(1L, 5L),
                LockKeyBuilder.itemWarehouse(1L, 8L, 2L, 3L, 4L), LockKeyBuilder.wmsPickingPool(1L, 2L, 3L, 8L),
                LockKeyBuilder.itemLocation(1L, 2L, 3L, 10L, 8L, 5L),
                LockKeyBuilder.itemLocation(1L, 2L, 3L, 20L, 8L, 5L));
        assertThat(closed).containsExactlyElementsOf(fromRequest ? List.of("direct", "links", "linked")
                : List.of("direct", "links"));
        verify(entityManager).detach(picked);
        if (fromRequest) {
            verify(executionRepo).streamAllByCompanyIdAndIdIn(1L, Set.of(12L));
        } else {
            Mockito.verify(executionRepo, Mockito.never()).streamAllByCompanyIdAndIdIn(anyLong(), anySet());
        }
    }
}
