package com.xdp.inv.wms.operation.service.outbound;

import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestLine;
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
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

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

    @Test
    void resolvesOfficialStockIdsAndPreservesSourceFromReference() {
        WmsTaskLine line = requestPickingLine(30L, "1");
        line.setRequestHeaderId(null);
        line.setRequestAllocationId(null);
        line.setInventoryStockId(null);
        mockAllocation("5");

        service.synchronize(context, pickingTask(), List.of(line));

        assertEquals(10L, line.getRequestHeaderId());
        assertEquals(500L, line.getRequestAllocationId());
        assertEquals(600L, line.getInventoryStockId());
        assertEquals("OFFICIAL_STOCK", line.getStockSource());
        verify(fulfillmentRepo).saveAll(any());
    }

    @Test
    void rejectsAggregateQuantityAboveReservationBeforeSavingFulfillment() {
        mockAllocation("5");

        assertThrows(BusinessException.class, () -> service.synchronize(context, pickingTask(), List.of(
                requestPickingLine(30L, "3"), requestPickingLine(31L, "3"))));

        verify(fulfillmentRepo, never()).saveAll(any());
    }

    @Test
    void rejectsReservationAlreadyPlannedByAnotherPicking() {
        mockAllocation("5");
        when(fulfillmentRepo.streamAllByCompanyIdAndRequestLineIdIn(1L, Set.of(101L)))
                .thenAnswer(ignored -> Stream.of(pickingFulfillment(21L, "4")));

        assertThrows(BusinessException.class, () -> service.synchronize(context, pickingTask(),
                List.of(requestPickingLine(30L, "2"))));

        verify(fulfillmentRepo, never()).saveAll(any());
    }

    @Test
    void doesNotDoubleCountOwnPlanOrQuantityAlreadyClaimedByGi() {
        mockAllocation("2");
        WmsRequestFulfillment giClaim = WmsRequestFulfillment.builder().requestAllocationId(500L)
                .documentType("GI").state("CLAIMED").status(ApplicationConstants.STATUS_ACTIVE)
                .claimedQuantity(new BigDecimal("3")).build();
        when(fulfillmentRepo.streamAllByCompanyIdAndRequestLineIdIn(1L, Set.of(101L)))
                .thenAnswer(ignored -> Stream.of(pickingFulfillment(20L, "1"),
                        pickingFulfillment(21L, "4"), giClaim));

        assertDoesNotThrow(() -> service.synchronize(context, pickingTask(),
                List.of(requestPickingLine(30L, "1"))));
    }

    @Test
    void cancelledPickingPlansReleaseAllThreeUnitsForReplacementWithoutReleasingRequestReservation() {
        WmsTaskLine firstLine = requestPickingLine(30L, "1");
        WmsTaskLine secondLine = requestPickingLine(31L, "2");
        WmsRequestFulfillment first = pickingFulfillment(20L, "1");
        first.setTaskLineId(30L);
        WmsRequestFulfillment second = pickingFulfillment(20L, "2");
        second.setTaskLineId(31L);
        when(fulfillmentRepo.streamAllByCompanyIdAndTaskLineIdIn(1L, Set.of(30L, 31L)))
                .thenAnswer(ignored -> Stream.of(first, second));

        service.cancelUnexecuted(context, List.of(firstLine, secondLine));

        assertEquals(ApplicationConstants.WmsFulfillmentState.CANCELLED.name(), first.getState());
        assertEquals(ApplicationConstants.WmsFulfillmentState.CANCELLED.name(), second.getState());
        assertEquals(new BigDecimal("1"), first.getClaimedQuantity());
        assertEquals(new BigDecimal("2"), second.getClaimedQuantity());
        verifyNoInteractions(allocationRepo, requestLineRepo, taskLineRepo);

        mockAllocation("3");
        when(fulfillmentRepo.streamAllByCompanyIdAndRequestLineIdIn(1L, Set.of(101L)))
                .thenAnswer(ignored -> Stream.of(first, second));
        WmsTask replacement = pickingTask();
        replacement.setId(21L);
        WmsTaskLine replacementLine = requestPickingLine(32L, "3");
        replacementLine.setTaskId(21L);

        assertDoesNotThrow(() -> service.synchronize(context, replacement, List.of(replacementLine)));

        assertEquals(500L, replacementLine.getRequestAllocationId());
        verify(allocationRepo, never()).saveAll(any());
    }

    private void mockAllocation(String remaining) {
        when(requestLineRepo.findAllByCompanyIdAndIdIn(1L, Set.of(101L)))
                .thenReturn(List.of(WmsRequestLine.builder().id(101L).headerId(10L).build()));
        when(allocationRepo.findData(eq(1L), eq(Set.of(10L)), eq(Set.of(101L)), any(), any()))
                .thenAnswer(ignored -> Stream.of(ItemWarehouseAllocation.builder().id(500L).headerId(10L)
                        .transactionId(101L).itemWarehouseId(600L).itemId(6L).siteId(2L).warehouseId(3L)
                        .remainingQuantity(new BigDecimal(remaining)).build()));
    }

    private WmsTask pickingTask() {
        return WmsTask.builder().id(20L).companyId(1L).taskType("PICKING").build();
    }

    private WmsTaskLine requestPickingLine(Long id, String quantity) {
        return WmsTaskLine.builder().id(id).taskId(20L).companyId(1L).refType("REQ-GI").refId(101L)
                .requestHeaderId(10L).requestAllocationId(500L).inventoryStockId(600L)
                .itemId(6L).siteId(2L).warehouseId(3L).lotId(7L).stockSource("OFFICIAL_STOCK")
                .quantity(new BigDecimal(quantity)).build();
    }

    private WmsRequestFulfillment pickingFulfillment(Long taskId, String quantity) {
        return WmsRequestFulfillment.builder().taskId(taskId).requestAllocationId(500L)
                .documentType("PICKING").state("PICKING_PLANNED").status(ApplicationConstants.STATUS_ACTIVE)
                .claimedQuantity(new BigDecimal(quantity)).issuedQuantity(BigDecimal.ZERO).build();
    }
}
