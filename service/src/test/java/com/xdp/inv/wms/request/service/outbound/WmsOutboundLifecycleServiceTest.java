package com.xdp.inv.wms.request.service.outbound;

import com.xdp.inv.wms.request.service.allocation.WmsRequestAllocationService;
import com.xdp.inv.wms.request.service.outbound.WmsOutboundLifecycleService;

import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.request.dto.WmsOutboundSummaryDTO;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsEnrichmentService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsOutboundLifecycleServiceTest {

    @Mock private WmsRequestHeaderRepo requestHeaderRepo;
    @Mock private WmsRequestLineRepo requestLineRepo;
    @Mock private WmsRequestFulfillmentRepo fulfillmentRepo;
    @Mock private ItemWarehouseAllocationRepo allocationRepo;
    @Mock private WmsRequestAllocationService allocationService;
    @Mock private WmsConfigService configService;
    @Mock private WmsEnrichmentService enrichmentService;
    @Mock private RedisLockService redisLockService;
    @Mock private TransactionTemplate transactionTemplate;

    private WmsOutboundLifecycleService service;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        service = new WmsOutboundLifecycleService(
                requestHeaderRepo,
                requestLineRepo,
                fulfillmentRepo,
                allocationRepo,
                allocationService,
                configService,
                enrichmentService,
                redisLockService,
                transactionTemplate
        );
        context = RequestContext.of(1L, "tester");
    }

    @Test
    void reconcilesRequestedReservedClaimedPickedAndIssued() {
        WmsRequestHeader header = WmsRequestHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("REQ-GI-001")
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();
        WmsRequestLine line = WmsRequestLine.builder()
                .id(20L)
                .headerId(10L)
                .itemId(30L)
                .siteId(40L)
                .warehouseId(50L)
                .unit("EA")
                .reqQuantity(BigDecimal.TEN)
                .executedQuantity(BigDecimal.valueOf(4))
                .build();
        ItemWarehouseAllocation allocation = ItemWarehouseAllocation.builder()
                .transactionId(20L)
                .reservedQuantity(BigDecimal.TEN)
                .build();
        WmsRequestFulfillment fulfillment = WmsRequestFulfillment.builder()
                .id(60L)
                .requestLineId(20L)
                .invHeaderId(70L)
                .invTransactionId(80L)
                .documentType(ApplicationConstants.TransactionType.GI.getValue())
                .claimedQuantity(BigDecimal.valueOf(6))
                .pickedQuantity(BigDecimal.valueOf(5))
                .issuedQuantity(BigDecimal.valueOf(4))
                .varianceQuantity(BigDecimal.valueOf(-2))
                .state(ApplicationConstants.WmsFulfillmentState.ISSUED.name())
                .build();

        when(requestHeaderRepo.findByCompanyIdAndId(1L, 10L))
                .thenReturn(Optional.of(header));
        when(requestLineRepo.streamAllByCompanyIdAndHeaderId(1L, 10L))
                .thenReturn(Stream.of(line));
        when(fulfillmentRepo.streamAllByCompanyIdAndRequestLineIdIn(
                1L,
                java.util.Set.of(20L)
        )).thenReturn(Stream.of(fulfillment));
        when(allocationRepo.streamAllByCompanyIdAndTypeAndHeaderIdAndStatus(
                1L,
                ApplicationConstants.AllocationType.REQ_GI.getValue(),
                10L,
                ApplicationConstants.STATUS_ACTIVE
        )).thenReturn(Stream.of(allocation));

        WmsOutboundSummaryDTO result = service.getSummary(context, 10L);

        assertEquals(BigDecimal.TEN, result.getRequestedQuantity());
        assertEquals(BigDecimal.TEN, result.getReservedQuantity());
        assertEquals(BigDecimal.valueOf(6), result.getClaimedQuantity());
        assertEquals(BigDecimal.valueOf(5), result.getPickedQuantity());
        assertEquals(BigDecimal.valueOf(4), result.getIssuedQuantity());
        assertEquals(BigDecimal.valueOf(4), result.getRemainingToClaim());
        assertEquals(BigDecimal.valueOf(6), result.getRemainingToIssue());
        assertEquals(BigDecimal.valueOf(-2), result.getVarianceQuantity());
    }
}
