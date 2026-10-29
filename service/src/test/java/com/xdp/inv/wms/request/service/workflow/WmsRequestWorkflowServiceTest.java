package com.xdp.inv.wms.request.service.workflow;

import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.request.handler.workflow.WmsRequestWorkflowHandler;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.request.service.outbound.WmsAutomaticPickingService;
import com.xdp.inv.wms.request.service.workflow.WmsRequestWorkflowService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.*;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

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
    @Mock
    private ItemService itemService;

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
                automaticPickingService,
                itemService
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

    @ParameterizedTest
    @ValueSource(strings = {"req-gi-01", "REQ GI", "REQ@01"})
    void invalidStoredCodeBlocksWorkflowAndReservation(String code) {
        WmsRequestHeader header = WmsRequestHeader.builder().id(10L).companyId(1L).code(code)
                .type("REQ-GI").status(ApplicationConstants.STATUS_NEW).build();

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(service, "startLocked", context, header))
                .isInstanceOf(BusinessException.class);
        header.setStatus(ApplicationConstants.STATUS_PENDING);
        when(headerRepo.findFirstByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(header));
        assertThatThrownBy(() -> service.approve(context, 10L)).isInstanceOf(BusinessException.class);

        assertThat(header.getStatus()).isEqualTo(ApplicationConstants.STATUS_PENDING);
        verifyNoInteractions(handler, automaticPickingService, itemService);
        verify(headerRepo, never()).save(any());
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "REQ-GR,0,item,6403", "REQ-GI,0,item,6403", "REQ-TRANSFER,0,item,6403",
            "REQ-GR,1,service,6413", "REQ-GI,1,service,6413", "REQ-TRANSFER,1,service,6413",
            "REQ-GR,1,asset,6413", "REQ-GI,1,asset,6413", "REQ-TRANSFER,1,asset,6413"})
    void invalidItemBlocksSubmissionAndApprovalBeforeWorkflowOrAllocation(String type, int status, String itemType, String code) {
        WmsRequestHeader header = WmsRequestHeader.builder().id(10L).companyId(1L)
                .code(type + "-001").type(type).status(ApplicationConstants.STATUS_NEW).build();
        when(handler.supports(header)).thenReturn(true);
        ItemRepo itemRepo = mock(ItemRepo.class);
        ReflectionTestUtils.setField(itemService, "itemRepo", itemRepo);
        doCallRealMethod().when(itemService).validateActiveItems(context, Set.of(20L));
        when(itemRepo.findItemDTOByIds(1L, Set.of(20L))).thenAnswer(call -> Stream.of(
                ItemDTO.builder().id(20L).code("ITEM-20").status(status).itemType(itemType).build()));
        when(lineRepo.findByCompanyIdAndHeaderId(1L, 10L)).thenReturn(List.of(
                WmsRequestLine.builder().itemId(20L).build(),
                WmsRequestLine.builder().itemId(20L).build()));

        assertThatThrownBy(() -> ReflectionTestUtils.invokeMethod(
                service, "startLocked", context, header))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getCode()).isEqualTo(code));
        header.setStatus(ApplicationConstants.STATUS_PENDING);
        when(headerRepo.findFirstByCompanyIdAndId(1L, 10L)).thenReturn(Optional.of(header));
        assertThatThrownBy(() -> service.approve(context, 10L))
                .isInstanceOfSatisfying(BusinessException.class,
                        error -> assertThat(error.getCode()).isEqualTo(code));
        assertThat(header.getStatus()).isEqualTo(ApplicationConstants.STATUS_PENDING);
        verify(itemRepo, times(2)).findItemDTOByIds(1L, Set.of(20L));
        verify(handler, never()).onStartRequest(any(), any());
        verify(handler, never()).startWorkflow(any(), any());
        verify(handler, never()).onApprove(any(), any());
        verify(headerRepo, never()).save(any());
        verifyNoInteractions(automaticPickingService);
    }
}
