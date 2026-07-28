package com.xdp.inv.service;

import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsPickingExecutionCode;
import com.xdp.inv.wms.operation.model.WmsPickingIssueLink;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionCodeRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingIssueLinkRepo;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ItemWarehouseAllocationServicePickingTest {

    @Mock ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    @Mock ItemWarehouseRepo itemWarehouseRepo;
    @Mock LotTransactionRepo lotTransactionRepo;
    @Mock InvTransactionRepo invTransactionRepo;
    @Mock ItemClient itemClient;
    @Mock ItemSiteService itemSiteService;
    @Mock ItemWarehouseService itemWarehouseService;
    @Mock LotService lotService;
    @Mock ItemExchangeService itemExchangeService;
    @Mock ConfigService configService;
    @Mock WmsRequestFulfillmentRepo fulfillmentRepo;
    @Mock WmsRequestLineRepo requestLineRepo;
    @Mock WmsRequestHeaderRepo requestHeaderRepo;
    @Mock WmsPickingExecutionRepo pickingExecutionRepo;
    @Mock WmsPickingExecutionCodeRepo pickingExecutionCodeRepo;
    @Mock WmsPickingIssueLinkRepo pickingIssueLinkRepo;

    @InjectMocks
    ItemWarehouseAllocationService service;

    @Test
    void recomputesPartialIssueFromAllActiveLinksAndIgnoresCancelledLinks() {
        RequestContext context = RequestContext.of(1L, "tester");

        WmsRequestFulfillment giFulfillment = WmsRequestFulfillment.builder()
                .requestHeaderId(10L)
                .requestLineId(11L)
                .requestAllocationId(20L)
                .documentAllocationId(21L)
                .documentType(ApplicationConstants.TransactionType.GI.getValue())
                .claimedQuantity(new BigDecimal("4"))
                .issuedQuantity(BigDecimal.ZERO)
                .varianceQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.CLAIMED.name())
                .build();
        ItemWarehouseAllocation parent = ItemWarehouseAllocation.builder()
                .id(20L)
                .executedQuantity(new BigDecimal("10"))
                .remainingQuantity(BigDecimal.ZERO)
                .reservedQuantity(new BigDecimal("10"))
                .build();
        ItemWarehouseAllocation child = ItemWarehouseAllocation.builder()
                .id(21L)
                .executedQuantity(new BigDecimal("4"))
                .remainingQuantity(BigDecimal.ZERO)
                .reservedQuantity(new BigDecimal("4"))
                .build();
        WmsRequestLine requestLine = WmsRequestLine.builder()
                .id(11L)
                .headerId(10L)
                .reqQuantity(new BigDecimal("10"))
                .executedQuantity(BigDecimal.ZERO)
                .build();
        WmsRequestHeader requestHeader = WmsRequestHeader.builder()
                .id(10L)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();

        WmsPickingExecution execution = WmsPickingExecution.builder()
                .id(30L)
                .taskLineId(31L)
                .quantity(new BigDecimal("10"))
                .issuedQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .build();
        WmsPickingExecutionCode executionCode = WmsPickingExecutionCode.builder()
                .executionId(30L)
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .build();
        WmsRequestFulfillment pickingFulfillment = WmsRequestFulfillment.builder()
                .taskLineId(31L)
                .documentType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .claimedQuantity(new BigDecimal("10"))
                .issuedQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.PICKED.name())
                .build();

        WmsPickingIssueLink current = issueLink(30L, 100L, "4", ApplicationConstants.STATUS_ACTIVE);
        WmsPickingIssueLink previous = issueLink(30L, 99L, "2", ApplicationConstants.STATUS_ACTIVE);
        WmsPickingIssueLink cancelled = issueLink(30L, 98L, "9", ApplicationConstants.STATUS_CANCELLED);

        when(fulfillmentRepo.streamAllByCompanyIdAndInvHeaderId(1L, 100L))
                .thenReturn(Stream.of(giFulfillment));
        when(itemWarehouseAllocationRepo.findByCompanyIdAndIdIn(1L, Set.of(21L)))
                .thenReturn(Stream.of(child));
        when(itemWarehouseAllocationRepo.findByCompanyIdAndIdIn(1L, Set.of(20L)))
                .thenReturn(Stream.of(parent));
        when(requestLineRepo.findAllByCompanyIdAndHeaderIdIn(1L, Set.of(10L)))
                .thenReturn(java.util.List.of(requestLine));
        when(fulfillmentRepo.streamAllByCompanyIdAndRequestLineIdIn(1L, Set.of(11L)))
                .thenReturn(Stream.of(giFulfillment));
        when(requestHeaderRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(10L)))
                .thenReturn(Stream.of(requestHeader));
        when(pickingIssueLinkRepo.streamAllByCompanyIdAndInvHeaderId(1L, 100L))
                .thenReturn(Stream.of(current));
        when(pickingExecutionRepo.streamAllByCompanyIdAndIdIn(1L, Set.of(30L)))
                .thenReturn(Stream.of(execution));
        when(pickingIssueLinkRepo.streamAllByCompanyIdAndPickingExecutionIdIn(1L, Set.of(30L)))
                .thenReturn(Stream.of(current, previous, cancelled));
        when(pickingExecutionCodeRepo.streamAllByCompanyIdAndExecutionIdIn(1L, Set.of(30L)))
                .thenReturn(Stream.of(executionCode));
        when(fulfillmentRepo.streamAllByCompanyIdAndTaskLineIdIn(1L, Set.of(31L)))
                .thenReturn(Stream.of(pickingFulfillment));
        when(pickingExecutionRepo.streamAllByCompanyIdAndTaskLineIdIn(1L, Set.of(31L)))
                .thenReturn(Stream.of(execution));

        service.completeRequestGI(context, 100L);

        assertEquals(new BigDecimal("6"), execution.getIssuedQuantity());
        assertEquals(ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name(), execution.getState());
        assertEquals(ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name(), executionCode.getState());
        assertEquals(new BigDecimal("6"), pickingFulfillment.getIssuedQuantity());
        assertEquals(ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name(), pickingFulfillment.getState());
        assertEquals(new BigDecimal("4"), requestLine.getExecutedQuantity());
        assertEquals(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode(), requestHeader.getState());
    }

    private WmsPickingIssueLink issueLink(
            Long executionId,
            Long invHeaderId,
            String quantity,
            Integer status
    ) {
        return WmsPickingIssueLink.builder()
                .pickingExecutionId(executionId)
                .invHeaderId(invHeaderId)
                .quantity(new BigDecimal(quantity))
                .status(status)
                .build();
    }
}
