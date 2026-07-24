package com.xdp.inv.wms.outbound.model;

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
    void createsClaimLinkBetweenRequestAndGiAllocation() {
        RequestContext context = RequestContext.of(1L, "tester");

        ItemWarehouseAllocation parent = ItemWarehouseAllocation.builder()
                .id(100L)
                .headerId(200L)
                .transactionId(300L)
                .build();

        ItemWarehouseAllocation child = ItemWarehouseAllocation.builder()
                .id(400L)
                .build();

        InvHeader giHeader = InvHeader.builder()
                .id(500L)
                .build();

        InvTransaction giTransaction = InvTransaction.builder()
                .id(600L)
                .build();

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
        assertEquals(400L, fulfillment.getGiAllocationId());
        assertEquals(500L, fulfillment.getInvHeaderId());
        assertEquals(600L, fulfillment.getInvTransactionId());
        assertEquals(BigDecimal.TEN, fulfillment.getClaimedQuantity());
        assertEquals(
                ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                fulfillment.getState()
        );
    }
}
