package com.xdp.inv.wms.request.service.outbound;

import com.xdp.inv.wms.request.service.allocation.WmsRequestAllocationService;
import com.xdp.inv.wms.request.service.outbound.WmsOutboundVarianceService;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.request.dto.WmsOutboundVarianceDTO;
import com.xdp.inv.wms.request.dto.WmsOutboundVarianceRequest;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsOutboundVarianceRepo;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsOutboundVarianceServiceTest {

    @Mock private WmsRequestFulfillmentRepo fulfillmentRepo;
    @Mock private WmsRequestLineRepo requestLineRepo;
    @Mock private WmsOutboundVarianceRepo varianceRepo;
    @Mock private InvHeaderRepo invHeaderRepo;
    @Mock private InvTransactionRepo invTransactionRepo;
    @Mock private WmsTaskLineRepo taskLineRepo;
    @Mock private WmsTaskRepo taskRepo;
    @Mock private WmsRequestAllocationService allocationService;
    @Mock private WmsConfigService configService;
    @Mock private RedisLockService redisLockService;
    @Mock private TransactionTemplate transactionTemplate;

    private WmsOutboundVarianceService service;
    private RequestContext context;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        service = new WmsOutboundVarianceService(
                fulfillmentRepo,
                requestLineRepo,
                varianceRepo,
                invHeaderRepo,
                invTransactionRepo,
                taskLineRepo,
                taskRepo,
                allocationService,
                configService,
                redisLockService,
                transactionTemplate
        );
        context = RequestContext.of(1L, "tester");

        when(redisLockService.executeMultiLock(
                anyList(),
                any(),
                eq(2),
                eq(100L)
        )).thenAnswer(invocation ->
                ((Supplier<WmsOutboundVarianceDTO>) invocation.getArgument(1)).get()
        );
        when(transactionTemplate.execute(any())).thenAnswer(invocation ->
                ((TransactionCallback<WmsOutboundVarianceDTO>)
                        invocation.getArgument(0)).doInTransaction(null)
        );
    }

    @Test
    void rejectsOverIssueWhenTenantUsesStrictPolicy() {
        WmsRequestFulfillment fulfillment = WmsRequestFulfillment.builder()
                .id(10L)
                .companyId(1L)
                .requestHeaderId(20L)
                .requestLineId(30L)
                .invHeaderId(40L)
                .documentType(ApplicationConstants.TransactionType.GI.getValue())
                .claimedQuantity(BigDecimal.TEN)
                .pickedQuantity(BigDecimal.ZERO)
                .state(ApplicationConstants.WmsFulfillmentState.CLAIMED.name())
                .build();
        WmsRequestLine line = WmsRequestLine.builder()
                .id(30L)
                .companyId(1L)
                .itemId(50L)
                .siteId(60L)
                .warehouseId(70L)
                .build();
        InvHeader gi = InvHeader.builder()
                .id(40L)
                .companyId(1L)
                .transaction(ApplicationConstants.TransactionType.GI.getValue())
                .requestSourceType(
                        ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                )
                .status(ApplicationConstants.STATUS_PENDING)
                .build();
        TenantWmsConfig config = TenantWmsConfig.builder()
                .overIssuePolicy(ApplicationConstants.WmsOverIssuePolicy.STRICT.getCode())
                .allowPartialIssue(true)
                .build();

        when(fulfillmentRepo.findByCompanyIdAndId(1L, 10L))
                .thenReturn(Optional.of(fulfillment));
        when(requestLineRepo.findById(30L)).thenReturn(Optional.of(line));
        when(invHeaderRepo.findByCompanyIdAndId(1L, 40L))
                .thenReturn(Optional.of(gi));
        when(varianceRepo.existsByCompanyIdAndFulfillmentIdAndState(
                1L,
                10L,
                ApplicationConstants.WmsOutboundDecisionState.PENDING.getCode()
        )).thenReturn(false);
        when(configService.getWmsConfig(context)).thenReturn(config);

        WmsOutboundVarianceRequest request = new WmsOutboundVarianceRequest(
                BigDecimal.valueOf(12),
                "Khách tăng số lượng"
        );

        assertThrows(
                BusinessException.class,
                () -> service.create(context, 10L, request)
        );
    }
}
