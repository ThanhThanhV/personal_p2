package com.xdp.inv.wms.request.service.workflow;

import com.xdp.inv.wms.request.service.outbound.WmsAutomaticPickingService;
import com.xdp.inv.wms.request.service.workflow.WmsRequestWorkflowService;

import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.request.handler.workflow.WmsRequestWorkflowHandler;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsRequestWorkflowServiceTest {

    @Mock
    private WmsRequestWorkflowHandler handler;
    @Mock
    private WmsRequestHeaderRepo headerRepo;
    @Mock
    private WmsRequestLineRepo lineRepo;
    @Mock
    private RedisLockService redisLockService;
    @Mock
    private TransactionTemplate transactionTemplate;
    @Mock
    private WmsAutomaticPickingService automaticPickingService;

    private WmsRequestWorkflowService service;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        service = new WmsRequestWorkflowService(
                List.of(handler),
                headerRepo,
                lineRepo,
                redisLockService,
                transactionTemplate,
                automaticPickingService
        );
        context = RequestContext.of(1L, "approver");
        when(redisLockService.execute(anyString(), any())).thenAnswer(invocation ->
                invocation.<Supplier<WmsRequestHeader>>getArgument(1).get());
        when(transactionTemplate.execute(any())).thenAnswer(invocation ->
                invocation.<org.springframework.transaction.support.TransactionCallback<WmsRequestHeader>>
                        getArgument(0).doInTransaction(null));
    }

    @Test
    void retryingApprovedOutboundRequestRepairsMissingAutomaticPicking() {
        WmsRequestHeader approved = WmsRequestHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("REQ-GI-001")
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();
        when(headerRepo.findFirstByCompanyIdAndId(1L, 10L))
                .thenReturn(Optional.of(approved));

        WmsRequestHeader result = service.approve(context, 10L);

        assertSame(approved, result);
        verify(automaticPickingService).ensureAfterApproval(context, approved);
        verify(handler, never()).onApprove(context, approved);
        verify(headerRepo, never()).save(approved);
    }
}
