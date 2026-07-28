package com.xdp.inv.wms.request.model;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class WmsRequestFulfillmentTest {

    @Test
    void createsPickingPlanBeforeGiExists() {
        RequestContext context = RequestContext.of(1L, "planner");
        ItemWarehouseAllocation allocation = ItemWarehouseAllocation.builder()
                .id(100L)
                .build();

        WmsRequestFulfillment fulfillment = WmsRequestFulfillment.pickingPlanned(
                context,
                200L,
                300L,
                allocation,
                400L,
                500L,
                BigDecimal.TEN
        );

        assertEquals(200L, fulfillment.getRequestHeaderId());
        assertEquals(300L, fulfillment.getRequestLineId());
        assertEquals(400L, fulfillment.getTaskId());
        assertEquals(500L, fulfillment.getTaskLineId());
        assertEquals(null, fulfillment.getInvHeaderId());
        assertEquals(
                ApplicationConstants.WmsFulfillmentState.PICKING_PLANNED.name(),
                fulfillment.getState()
        );
    }

    @Test
    void createsClaimLinkBetweenRequestAndGiAllocation() {
        RequestContext context = RequestContext.of(1L, "tester");
        ItemWarehouseAllocation parent = ItemWarehouseAllocation.builder()
                .id(100L).headerId(200L).transactionId(300L).build();
        ItemWarehouseAllocation child = ItemWarehouseAllocation.builder().id(400L).build();
        InvHeader giHeader = InvHeader.builder().id(500L).build();
        InvTransaction giTransaction = InvTransaction.builder().id(600L).build();

        WmsRequestFulfillment fulfillment = WmsRequestFulfillment.claimed(
                context,
                parent.getHeaderId(),
                parent.getTransactionId(),
                parent,
                giHeader,
                giTransaction,
                child,
                BigDecimal.TEN
        );

        assertEquals(100L, fulfillment.getRequestAllocationId());
        assertEquals(400L, fulfillment.getDocumentAllocationId());
        assertEquals(500L, fulfillment.getInvHeaderId());
        assertEquals(600L, fulfillment.getInvTransactionId());
        assertEquals(BigDecimal.TEN, fulfillment.getClaimedQuantity());
        assertEquals(
                ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                fulfillment.getState()
        );
    }

    @Test
    void keepsApprovedVarianceAuditOnFulfillment() {
        RequestContext context = RequestContext.of(1L, "approver");
        WmsRequestFulfillment fulfillment = WmsRequestFulfillment.builder()
                .claimedQuantity(BigDecimal.TEN)
                .build();

        fulfillment.approveVariance(
                context,
                BigDecimal.valueOf(12),
                BigDecimal.valueOf(2),
                "Khách tăng số lượng"
        );

        assertEquals(BigDecimal.valueOf(12), fulfillment.getClaimedQuantity());
        assertEquals(BigDecimal.valueOf(2), fulfillment.getVarianceQuantity());
        assertEquals(
                ApplicationConstants.WmsOutboundDecisionState.APPROVED.getCode(),
                fulfillment.getVarianceState()
        );
        assertEquals("approver", fulfillment.getVarianceApprovedBy());
    }
}
