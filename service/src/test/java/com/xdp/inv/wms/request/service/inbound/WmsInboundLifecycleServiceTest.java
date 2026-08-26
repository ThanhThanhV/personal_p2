package com.xdp.inv.wms.request.service.inbound;

import com.xdp.inv.handler.ref_usage.RefUsagePoProcessor;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.wms.request.dto.WmsInboundCloseRequest;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsInboundLifecycleServiceTest {

    @Mock private WmsRequestHeaderRepo headerRepo;
    @Mock private WmsRequestLineRepo lineRepo;
    @Mock private InvTransactionRepo invTransactionRepo;
    @Mock private RefUsagePoProcessor refUsagePoProcessor;
    @Mock private RedisLockService redisLockService;
    @Mock private TransactionTemplate transactionTemplate;

    private WmsInboundLifecycleService service;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        service = new WmsInboundLifecycleService(
                headerRepo,
                lineRepo,
                invTransactionRepo,
                refUsagePoProcessor,
                redisLockService,
                transactionTemplate
        );
        context = RequestContext.of(1L, "receiver");
        when(redisLockService.executeMultiLock(any(), any(), any(Integer.class), any(Long.class)))
                .thenAnswer(invocation ->
                        invocation.<Supplier<WmsRequestHeaderDTO>>getArgument(1).get());
        when(transactionTemplate.execute(any())).thenAnswer(invocation ->
                ((TransactionCallback<?>) invocation.getArgument(0))
                        .doInTransaction(null));
    }

    @Test
    void closesUnreceivedRemainderAndKeepsReceivedQuantityForAudit() {
        WmsRequestHeader header = inboundHeader();
        WmsRequestLine line = WmsRequestLine.builder()
                .id(11L)
                .headerId(10L)
                .companyId(1L)
                .reqQuantity(BigDecimal.TEN)
                .executedQuantity(BigDecimal.valueOf(8))
                .cancelledQuantity(BigDecimal.ZERO)
                .unit("EA")
                .build();
        when(headerRepo.findByCompanyIdAndId(1L, 10L))
                .thenReturn(Optional.of(header));
        when(lineRepo.findByCompanyIdAndHeaderId(1L, 10L))
                .thenReturn(List.of(line));
        when(invTransactionRepo.sumActiveQuantityByReferenceIds(
                1L,
                java.util.Set.of(11L),
                ApplicationConstants.TransactionType.GR.getValue(),
                java.util.Set.of(
                        ApplicationConstants.STATUS_NEW,
                        ApplicationConstants.STATUS_PENDING
                )
        )).thenReturn(Stream.empty());
        when(headerRepo.save(header)).thenReturn(header);

        WmsRequestHeaderDTO result = service.closePartial(
                context,
                10L,
                new WmsInboundCloseRequest(
                        "SUPPLIER_SHORT_DELIVERY",
                        "Nhà cung cấp không giao phần còn lại"
                )
        );

        assertThat(line.getReqQuantity()).isEqualByComparingTo("10");
        assertThat(line.getExecutedQuantity()).isEqualByComparingTo("8");
        assertThat(line.getCancelledQuantity()).isEqualByComparingTo("2");
        assertThat(result.getState()).isEqualTo(
                ApplicationConstants.WmsRequestState.CLOSED_PARTIAL.getCode()
        );
        assertThat(header.getStatus()).isEqualTo(ApplicationConstants.STATUS_APPROVED);
        assertThat(header.getCloseReasonCode())
                .isEqualTo("SUPPLIER_SHORT_DELIVERY");
        assertThat(header.getCloseReason())
                .isEqualTo("Nhà cung cấp không giao phần còn lại");
        verify(lineRepo).saveAll(List.of(line));
        verify(lineRepo).flush();

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<String>> lockKeys =
                org.mockito.ArgumentCaptor.forClass(List.class);
        verify(redisLockService).executeMultiLock(
                lockKeys.capture(),
                any(),
                org.mockito.ArgumentMatchers.eq(2),
                org.mockito.ArgumentMatchers.eq(100L)
        );
        assertThat(lockKeys.getValue()).contains(
                RedisLockService.LockKeyBuilder.wmsRequest(1L, 10L),
                RedisLockService.LockKeyBuilder.wmsSourceHeader(
                        1L,
                        ApplicationConstants.WmsRequestType.REQ_GR.getCode(),
                        "REQ-GR-001"
                )
        );
    }

    @Test
    void repeatedCloseReturnsExistingResultWithoutCancellingAgain() {
        WmsRequestHeader header = inboundHeader();
        header.setState(ApplicationConstants.WmsRequestState.CLOSED_PARTIAL.getCode());
        header.setCloseReasonCode("SUPPLIER_SHORT_DELIVERY");
        header.setCloseReason("Nhà cung cấp giao thiếu");
        when(headerRepo.findByCompanyIdAndId(1L, 10L))
                .thenReturn(Optional.of(header));

        WmsRequestHeaderDTO result = service.closePartial(
                context,
                10L,
                new WmsInboundCloseRequest(
                        "SUPPLIER_SHORT_DELIVERY",
                        "Nhà cung cấp giao thiếu"
                )
        );

        assertThat(result.getState()).isEqualTo(
                ApplicationConstants.WmsRequestState.CLOSED_PARTIAL.getCode()
        );
        verify(lineRepo, never()).findByCompanyIdAndHeaderId(1L, 10L);
        verify(refUsagePoProcessor, never()).cancel(any(), any());
        verify(refUsagePoProcessor, never()).save(any(), any());
    }

    @Test
    void releasesOnlyUnreceivedPoReferenceQuantity() {
        WmsRequestHeader header = inboundHeader();
        WmsRequestLine line = WmsRequestLine.builder()
                .id(11L)
                .headerId(10L)
                .companyId(1L)
                .itemId(20L)
                .reqQuantity(BigDecimal.TEN)
                .executedQuantity(BigDecimal.valueOf(8))
                .cancelledQuantity(BigDecimal.ZERO)
                .unit("EA")
                .refType(ApplicationConstants.WmsRefType.PO.getCode())
                .refHeaderCode("PO-001")
                .refId(30L)
                .build();
        when(headerRepo.findByCompanyIdAndId(1L, 10L))
                .thenReturn(Optional.of(header));
        when(lineRepo.findByCompanyIdAndHeaderId(1L, 10L))
                .thenReturn(List.of(line));
        when(invTransactionRepo.sumActiveQuantityByReferenceIds(
                1L,
                java.util.Set.of(11L),
                ApplicationConstants.TransactionType.GR.getValue(),
                java.util.Set.of(
                        ApplicationConstants.STATUS_NEW,
                        ApplicationConstants.STATUS_PENDING
                )
        )).thenReturn(Stream.empty());
        when(headerRepo.save(header)).thenReturn(header);

        service.closePartial(
                context,
                10L,
                new WmsInboundCloseRequest(
                        "SUPPLIER_SHORT_DELIVERY",
                        "Nhà cung cấp giao thiếu"
                )
        );

        @SuppressWarnings("unchecked")
        org.mockito.ArgumentCaptor<List<RefUsagePoDTO>> usages =
                org.mockito.ArgumentCaptor.forClass(List.class);
        verify(refUsagePoProcessor).cancel(
                org.mockito.ArgumentMatchers.eq(context),
                usages.capture()
        );
        assertThat(usages.getValue().getFirst().getQuantity())
                .isEqualByComparingTo("10");

        verify(refUsagePoProcessor).save(
                org.mockito.ArgumentMatchers.eq(context),
                usages.capture()
        );
        assertThat(usages.getValue().getFirst().getQuantity())
                .isEqualByComparingTo("8");
    }

    private WmsRequestHeader inboundHeader() {
        return WmsRequestHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("REQ-GR-001")
                .type(ApplicationConstants.WmsRequestType.REQ_GR.getCode())
                .status(ApplicationConstants.STATUS_APPROVED)
                .state(ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode())
                .build();
    }
}
