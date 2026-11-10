package com.xdp.inv.service;

import com.xdp.inv.integration.MdInventoryCatalog;

import com.xdp.inv.integration.MdItemExchangeService;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.serial.orchestration.SerialFacade;
import com.xdp.inv.service.header.InvHeaderWorkflowTestFixture;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.service.inbound.WmsInboundRequestExecutionService;
import com.xdp.inv.wms.request.service.transfer.WmsTransferRequestExecutionService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.workflow.sdk.service.WorkflowService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.redisson.api.RLock;
import org.redisson.api.RedissonClient;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InvHeaderServiceApprovalFailureTest {
    @Mock
    InvHeaderWriter headerWriter;

    @Mock
    InvHeaderRepo repo;
    @Mock
    InvTransactionRepo invTransactionRepo;
    @Mock
    LotTransactionRepo lotTransactionRepo;
    @Mock
    ItemWarehouseRepo itemWarehouseRepo;
    @Mock
    ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    @Mock
    TransactionTypeMappingService transactionTypeMappingService;
    @Mock
    WorkflowService workflowService;
    @Mock
    SupportService supportService;
    @Mock
    UnitSharedService unitSharedService;
    @Mock
    TransactionTypeSharedService transactionTypeSharedService;
    @Mock
    WmsInboundRequestExecutionService inboundRequestExecutionService;
    @Mock
    WmsTransferRequestExecutionService transferRequestExecutionService;
    @Mock
    WmsRequestHeaderRepo wmsRequestHeaderRepo;
    @Mock
    WmsTaskLineRepo wmsTaskLineRepo;
    @Mock
    RedisLockService redisLockService;
    @Mock
    TransactionTemplate transactionTemplate;
    @Mock
    SerialFacade serialFacade;
    @Mock
    AccountUsageValidator accountUsageValidator;
    @Mock
    PrdInvRefService prdInvRefService;
    @Mock
    GrPoRefService grPoRefService;

    @Mock
    ReceiptExpiryService receiptExpiryService;
    @InjectMocks
    InvHeaderService service;

    InvHeaderWorkflowTestFixture workflow;

    @BeforeEach
    void wireWorkflow() {
        workflow = InvHeaderWorkflowTestFixture.wire(service, this);
    }

    @ParameterizedTest
    @CsvSource({"1,false,false", "1,true,false", "3,false,false", "3,true,false",
            "1,false,true", "1,true,true", "3,false,true", "3,true,true"})
    void finishRequestKeepsAuditForOtherJpaCallbacksAndRestoresThreadContext(
            int status, boolean existingContext, boolean retryLock) throws Exception {
        RequestContext.clear();
        RequestContext threadContext = RequestContext.current();
        Instant previousTime = Instant.parse("2026-10-20T01:00:00Z");
        if (existingContext) {
            threadContext.setCompanyId(999L);
            threadContext.setRequester("previous-requester");
            threadContext.setRequestTime(previousTime);
        }
        RequestContext context = RequestContext.of(137L, "approver");
        context.setRequestTime(Instant.parse("2026-10-22T08:00:00Z"));
        InvHeader header = InvHeader.builder().id(100L).companyId(137L).code("GI-AUDIT-TEST")
                .transaction("GI").transType("GI-OTHER").requestSourceType("DIRECT")
                .status(ApplicationConstants.STATUS_PENDING).build();
        InvHeaderDTO dto = InvHeaderDTO.builder().id(header.getId()).code(header.getCode())
                .transaction("GI").transType("GI-OTHER").requestSourceType("DIRECT")
                .status(ApplicationConstants.STATUS_PENDING).build();
        when(repo.findByCompanyIdAndId(137L, header.getId())).thenReturn(Optional.of(header));
        when(repo.getById(137L, header.getId())).thenReturn(Optional.of(dto));
        when(invTransactionRepo.findByCompanyIdAndInvHeaderId(137L, header.getId()))
                .thenAnswer(call -> Stream.empty());
        when(wmsTaskLineRepo.streamAllByCompanyIdAndRefHeaderCode(137L, header.getCode()))
                .thenAnswer(call -> Stream.empty());
        AtomicReference<InvTransaction> dirtyTransaction = new AtomicReference<>();
        InvTransaction otherEntity = InvTransaction.builder().id(101L).build();
        when(headerWriter.update(context, header)).thenAnswer(call -> {
            dirtyTransaction.set(otherEntity);
            return header;
        });
        when(transactionTemplate.execute(any())).thenAnswer(call -> {
            Object result = call.<TransactionCallback<?>>getArgument(0)
                    .doInTransaction(mock(TransactionStatus.class));
            InvTransaction dirty = dirtyTransaction.getAndSet(null);
            if (dirty != null) {
                // Header dùng JDBC; entity khác vẫn cần @PreUpdate thật tại commit.
                ReflectionTestUtils.invokeMethod(dirty, "updateDate");
            }
            return result;
        });
        RedissonClient redisson = mock(RedissonClient.class);
        RLock lock = mock(RLock.class);
        AtomicInteger lockAttempts = new AtomicInteger();
        Thread callerThread = Thread.currentThread();
        when(redisson.getLock(anyString())).thenReturn(lock);
        when(lock.tryLock(anyLong(), eq(TimeUnit.SECONDS))).thenAnswer(call -> {
            assertThat(Thread.currentThread()).isSameAs(callerThread);
            assertThat(RequestContext.current().getCompanyId()).isEqualTo(137L);
            assertThat(RequestContext.current().getRequester()).isEqualTo("approver");
            return lockAttempts.incrementAndGet() >= (retryLock ? 2 : 1);
        });
        when(lock.isHeldByCurrentThread()).thenReturn(true);
        RedisLockService realLocks = new RedisLockService(redisson);
        when(redisLockService.executeMultiLock(anyList(), any(), eq(2), eq(100L)))
                .thenAnswer(call -> realLocks.executeMultiLock(call.getArgument(0),
                        call.<Supplier<?>>getArgument(1), call.getArgument(2), call.getArgument(3)));
        WmsGiExecutionPolicyService policy = mock(WmsGiExecutionPolicyService.class);
        when(policy.requiresLocalPicking(context, header)).thenReturn(true);
        if (status == ApplicationConstants.STATUS_APPROVED) {
            when(policy.requiresLocalPicking(context, dto)).thenReturn(true);
        }
        try (MockedStatic<StaticContextAccessor> accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(WmsGiExecutionPolicyService.class)).thenReturn(policy);
            accessor.when(() -> StaticContextAccessor.getBean(WmsTaskService.class))
                    .thenReturn(mock(WmsTaskService.class));
            service.finishRequest(context, status, WorkflowRequest.builder().rootId(header.getId()).build());
            assertThat(header.getStatus()).isEqualTo(status);
            assertThat(header.getUpdateBy()).isEqualTo("approver");
            assertThat(header.getModifiedDate()).isEqualTo(context.getRequestTime());
            assertThat(otherEntity.getUpdateBy()).isEqualTo("approver");
            assertThat(otherEntity.getModifiedDate()).isEqualTo(context.getRequestTime());
            // Cùng phiếu giữ cả invHeader và key WMS tương thích; retry thất bại trước khi lấy key đầu.
            assertThat(lockAttempts.get()).isEqualTo(retryLock ? 3 : 2);
            verify(headerWriter, times(1)).update(context, header);
            assertThat(RequestContext.current().getCompanyId()).isEqualTo(existingContext ? 999L : null);
            assertThat(RequestContext.current().getRequester()).isEqualTo(
                    existingContext ? "previous-requester" : null);
            assertThat(RequestContext.current().getRequestTime()).isEqualTo(existingContext ? previousTime : null);
        } finally {
            RequestContext.clear();
        }
    }

    @ParameterizedTest
    @MethodSource("invalidWorkflowAuditContexts")
    void finishRequestRejectsMissingAuditContextBeforeReadingOrWriting(RequestContext context) {
        BusinessException failure = assertThrows(BusinessException.class, () -> service.finishRequest(
                context, ApplicationConstants.STATUS_APPROVED,
                WorkflowRequest.builder().rootId(100L).build()));

        assertThat(failure.getCode()).isEqualTo(ApplicationConstants.ValidationCode.invalid_request.getCode());
        verifyNoInteractions(repo, redisLockService, transactionTemplate);
    }

    private static Stream<RequestContext> invalidWorkflowAuditContexts() {
        return Stream.of(null,
                RequestContext.builder().requester("approver").build(),
                RequestContext.builder().companyId(137L).build(),
                RequestContext.builder().companyId(137L).requester(" ").build());
    }

    @Test
    void finishRequestRestoresThreadContextWhenApprovalFails() {
        RequestContext.clear();
        RequestContext threadContext = RequestContext.current();
        threadContext.setCompanyId(999L);
        threadContext.setRequester("previous-requester");
        Instant previousTime = Instant.parse("2026-10-20T01:00:00Z");
        threadContext.setRequestTime(previousTime);
        RequestContext context = RequestContext.of(137L, "approver");
        IllegalStateException failure = new IllegalStateException("approval failed");
        when(repo.findByCompanyIdAndId(137L, 100L)).thenAnswer(call -> {
            assertThat(RequestContext.current().getCompanyId()).isEqualTo(137L);
            assertThat(RequestContext.current().getRequester()).isEqualTo("approver");
            assertThat(RequestContext.current().getRequestTime()).isEqualTo(context.getRequestTime());
            throw failure;
        });
        try {
            assertThat(assertThrows(IllegalStateException.class, () -> service.finishRequest(
                    context, ApplicationConstants.STATUS_APPROVED,
                    WorkflowRequest.builder().rootId(100L).build()))).isSameAs(failure);
            assertThat(RequestContext.current().getCompanyId()).isEqualTo(999L);
            assertThat(RequestContext.current().getRequester()).isEqualTo("previous-requester");
            assertThat(RequestContext.current().getRequestTime()).isEqualTo(previousTime);
        } finally {
            RequestContext.clear();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR", "TRANSFER", "ADJ-IN", "ADJ-OUT"})
    void approvalCalculationFailureMustPropagate(String transaction) {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(677134909626880L)
                .code("GR-TEST-001")
                .transaction(transaction)
                .transDate(Instant.now())
                .build();
        CalculationHandlerFactory calculationHandlerFactory = mock(
                CalculationHandlerFactory.class
        );
        InvAccountingService invAccountingService = mock(InvAccountingService.class);
        LogSyncDataService logSyncDataService = mock(LogSyncDataService.class);
        IllegalStateException serialFailure = new IllegalStateException(
                "serial persistence failed"
        );

        when(invAccountingService.getInvAccountByHeader(context, header.getId()))
                .thenReturn(List.of());
        doThrow(serialFailure).when(calculationHandlerFactory).calculateDetails(
                any(), anyString(), anyInt(), any(), anyBoolean()
        );

        try (MockedStatic<StaticContextAccessor> accessor = mockStatic(
                StaticContextAccessor.class
        )) {
            accessor.when(() -> StaticContextAccessor.getBean(
                    InvAccountingService.class
            )).thenReturn(invAccountingService);
            accessor.when(() -> StaticContextAccessor.getBean(
                    CalculationHandlerFactory.class
            )).thenReturn(calculationHandlerFactory);
            accessor.when(() -> StaticContextAccessor.getBean(
                    LogSyncDataService.class
            )).thenReturn(logSyncDataService);

            IllegalStateException exception = assertThrows(
                    IllegalStateException.class,
                    () -> workflow.posting().post(context,
                            header,
                            ApplicationConstants.STATUS_PENDING,
                            null
                    )
            );

            assertThat(exception).isSameAs(serialFailure);
            assertThat(AbstractCalculationHandler.SKIP_GL_SYNC.get()).isNotEqualTo(Boolean.TRUE);
        }
    }

    @ParameterizedTest
    @CsvSource({"TRANSFER,DIRECT", "ADJ-IN,AUDIT", "ADJ-OUT,AUDIT", "ADJ-IN,DIRECT", "ADJ-OUT,DIRECT", "ADJ-IN,INVOICE",
            "ADJ-OUT,INVOICE"})
    void approvalCalculatesOnceAndDefersGlUntilCommit(String transaction, String type) {
        RequestContext context = RequestContext.of(137L, "tester");
        long id = 677134909626882L;
        InvHeaderDTO dto = InvHeaderDTO.builder().id(id).code("TRANSFER-TEST")
                .transaction(transaction).transType(transaction).type(type)
                .status(ApplicationConstants.STATUS_PENDING).transDate(Instant.now()).build();
        InvHeader header = InvHeader.builder().id(id).companyId(137L)
                .transaction(transaction).type(type).requestSourceType("DIRECT")
                .status(ApplicationConstants.STATUS_PENDING).build();
        when(repo.getById(137L, id)).thenReturn(Optional.of(dto));
        when(repo.findByCompanyIdAndId(137L, id)).thenReturn(Optional.of(header));
        CalculationHandlerFactory factory = mock(CalculationHandlerFactory.class);
        InvAccountingService accounting = mock(InvAccountingService.class);
        LogSyncDataService logs = mock(LogSyncDataService.class);
        IntegrationService integration = mock(IntegrationService.class);
        when(accounting.getInvAccountByHeader(context, id)).thenReturn(List.of());

        try (MockedStatic<StaticContextAccessor> accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(CalculationHandlerFactory.class)).thenReturn(factory);
            accessor.when(() -> StaticContextAccessor.getBean(InvAccountingService.class)).thenReturn(accounting);
            accessor.when(() -> StaticContextAccessor.getBean(LogSyncDataService.class)).thenReturn(logs);
            accessor.when(() -> StaticContextAccessor.getBean(IntegrationService.class)).thenReturn(integration);
            TransactionSynchronizationManager.initSynchronization();
            try {
                workflow.finish(context, ApplicationConstants.STATUS_APPROVED, id);
                verify(factory).calculateDetails(context, transaction, ApplicationConstants.STATUS_PENDING, dto, true);
                verify(prdInvRefService).recordApproved(context, dto);
                assertThat(dto.getStatus()).isEqualTo(ApplicationConstants.STATUS_APPROVED);
                assertThat(AbstractCalculationHandler.SKIP_GL_SYNC.get()).isNotEqualTo(Boolean.TRUE);
                verifyNoInteractions(integration);
                assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
                TransactionSynchronizationManager.getSynchronizations().getFirst().afterCommit();
                verify(integration).syncErpGL(context, id, Set.of());

                assertThrows(BusinessException.class,
                        () -> workflow.finish(context, ApplicationConstants.STATUS_APPROVED, id));
                verify(factory, times(1)).calculateDetails(context, transaction, ApplicationConstants.STATUS_PENDING,
                        dto, true);
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }
        }
    }

    @Test
    void taoSuaVaHuyNhapKhoDiQuaSerialFacadeMoi() {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = InvHeader.builder()
                .id(677134909626880L)
                .companyId(137L)
                .transaction(ApplicationConstants.TransactionType.GR.getValue())
                .build();

        ReflectionTestUtils.invokeMethod(service, "createSerial", context, header);
        ReflectionTestUtils.invokeMethod(service, "updateSerial", context, header);
        ReflectionTestUtils.invokeMethod(service, "cancelSerialDraft", context, header);

        verify(serialFacade).create(context, header);
        verify(serialFacade).update(context, header);
        verify(serialFacade).cancel(context, header);
    }

    @Test
    void taoSuaVaHuyXuatKhoDiQuaSerialFacadeMoi() {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = InvHeader.builder()
                .id(677134909626881L)
                .companyId(137L)
                .transaction(ApplicationConstants.TransactionType.GI.getValue())
                .build();

        ReflectionTestUtils.invokeMethod(service, "createSerial", context, header);
        ReflectionTestUtils.invokeMethod(service, "updateSerial", context, header);
        ReflectionTestUtils.invokeMethod(service, "cancelSerialDraft", context, header);

        verify(serialFacade).create(context, header);
        verify(serialFacade).update(context, header);
        verify(serialFacade).cancel(context, header);
    }

    @Test
    void taoSuaVaHuyDieuChuyenDiQuaCungMotDauVaoSerial() {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = InvHeader.builder()
                .id(677134909626882L)
                .companyId(137L)
                .transaction(ApplicationConstants.TransactionType.TRANSFER.getValue())
                .build();

        ReflectionTestUtils.invokeMethod(service, "createSerial", context, header);
        ReflectionTestUtils.invokeMethod(service, "updateSerial", context, header);
        ReflectionTestUtils.invokeMethod(service, "cancelSerialDraft", context, header);

        verify(serialFacade).create(context, header);
        verify(serialFacade).update(context, header);
        verify(serialFacade).cancel(context, header);
    }

    @ParameterizedTest
    @CsvSource({"AUDIT,ADJ-IN", "AUDIT,ADJ-OUT", "DIRECT,ADJ-IN", "DIRECT,ADJ-OUT", "INVOICE,ADJ-IN",
            "INVOICE,ADJ-OUT"})
    void guiDuyetDieuChinhChiChuyenPendingKhongTinhTon(String type, String transaction) {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = adjustment(type, transaction, ApplicationConstants.STATUS_NEW);
        when(repo.findByCompanyIdAndId(137L, header.getId())).thenReturn(Optional.of(header));
        when(headerWriter.update(context, header)).thenReturn(header);
        when(lotTransactionRepo.findByCompanyIdAndInvHeaderId(137L, header.getId()))
                .thenAnswer(call -> Stream.of(LotTransaction.builder().id(10L).build()));
        if (!type.equals("AUDIT")) {
            when(invTransactionRepo.findByCompanyIdAndInvHeaderId(137L, header.getId()))
                    .thenAnswer(call -> Stream.of(InvTransaction.builder().id(20L).build()));
        }
        InvHeader pending = workflow.workflow().start(context, header.getId());
        assertThat(pending.getStatus()).isEqualTo(ApplicationConstants.STATUS_PENDING);
        verify(receiptExpiryService).validateDraft(context, header, false, true);
        verify(serialFacade).prepareForSubmission(context, header);
        verify(workflowService).startRequest(any(), any(), anyString(), anyString(), anyString(), any());
        verifyNoInteractions(itemWarehouseRepo, itemWarehouseAllocationRepo);
        assertThrows(BusinessException.class, () -> workflow.workflow().start(context, header.getId()));
        verify(headerWriter, times(1)).update(context, header);
    }

    @ParameterizedTest
    @CsvSource({"AUDIT,ADJ-IN,false", "AUDIT,ADJ-OUT,false", "DIRECT,ADJ-IN,false", "DIRECT,ADJ-OUT,false",
            "INVOICE,ADJ-IN,false", "INVOICE,ADJ-OUT,false",
            "AUDIT,ADJ-IN,true", "AUDIT,ADJ-OUT,true", "DIRECT,ADJ-IN,true", "DIRECT,ADJ-OUT,true",
            "INVOICE,ADJ-IN,true", "INVOICE,ADJ-OUT,true"})
    void huyDieuChinhChuaDuyetGiaiSerialKhongDaoTon(String type, String transaction, boolean pending) {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = adjustment(type, transaction,
                pending ? ApplicationConstants.STATUS_PENDING : ApplicationConstants.STATUS_NEW);
        when(repo.findByCompanyIdAndId(137L, header.getId())).thenReturn(Optional.of(header));
        when(invTransactionRepo.findByCompanyIdAndInvHeaderId(137L, header.getId()))
                .thenAnswer(call -> Stream.of(InvTransaction.builder().id(20L).build()));
        WorkflowRequest request = WorkflowRequest.builder().rootId(header.getId()).build();
        workflow.workflow().cancel(context,
                ApplicationConstants.STATUS_CANCELLED, request);
        assertThat(header.getStatus()).isEqualTo(ApplicationConstants.STATUS_CANCELLED);
        verify(serialFacade).cancel(context, header);
        if (pending) {
            verify(workflowService).cancelRequest(any(), any(), anyString(), anyString());
        } else {
            verifyNoInteractions(workflowService);
        }
        verify(headerWriter).update(context, header);
        verifyNoInteractions(itemWarehouseRepo, itemWarehouseAllocationRepo);
    }

    @ParameterizedTest
    @CsvSource({"AUDIT,ADJ-IN", "AUDIT,ADJ-OUT", "DIRECT,ADJ-IN", "DIRECT,ADJ-OUT", "INVOICE,ADJ-IN",
            "INVOICE,ADJ-OUT", "DIRECT,GR", "DIRECT,GI", "DIRECT,TRANSFER"})
    void khongDuocHuyPhieuDaGhiSoChiBangDoiTrangThai(String type, String transaction) {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = adjustment(type, transaction, ApplicationConstants.STATUS_APPROVED);
        when(repo.findByCompanyIdAndId(137L, header.getId())).thenReturn(Optional.of(header));
        WorkflowRequest request = WorkflowRequest.builder().rootId(header.getId()).build();
        try (MockedStatic<StaticContextAccessor> accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(WmsGiExecutionPolicyService.class))
                    .thenReturn(mock(WmsGiExecutionPolicyService.class));
            assertThrows(BusinessException.class,
                    () -> workflow.workflow().cancel(context, ApplicationConstants.STATUS_CANCELLED, request));
        }
        assertThat(header.getStatus()).isEqualTo(ApplicationConstants.STATUS_APPROVED);
        verify(repo, never()).save(any());
        verifyNoInteractions(serialFacade, workflowService, itemWarehouseRepo, itemWarehouseAllocationRepo);
    }

    private InvHeader adjustment(String type, String transaction, Integer status) {
        return InvHeader.builder().id(100L).companyId(137L).code("ADJ-TEST")
                .transaction(transaction).transType(transaction).transCode("IN008").type(type)
                .status(status).requestSourceType("DIRECT").currency("VND").period("202610")
                .transDate(Instant.parse("2026-10-16T00:00:00Z"))
                .documentDate(Instant.parse("2026-10-16T00:00:00Z")).build();
    }

    @Test
    void callbackGrPoLapKhongBaoRollbackLamMatKetQuaDaDuyet() {
        RequestContext context = RequestContext.of(137L, "approver");
        InvHeader header = adjustment("DIRECT", "GR", ApplicationConstants.STATUS_APPROVED);
        header.setTransType("GR-PO");
        when(repo.findByCompanyIdAndId(137L, header.getId())).thenReturn(Optional.of(header));
        when(repo.getById(137L, header.getId())).thenReturn(Optional.of(InvHeaderDTO.builder().id(header.getId())
                .companyId(137L).transaction("GR").transType("GR-PO").status(ApplicationConstants.STATUS_APPROVED)
                .build()));
        assertThrows(BusinessException.class, () -> workflow.finish(context, ApplicationConstants.STATUS_APPROVED,
                header.getId()));
        verify(grPoRefService, never()).reportApprovalResult(any(), any());
        verify(headerWriter, never()).post(any(), any());
    }

    @Test
    void guiDuyetGrPoDongBoTrangThaiDongVaKhongTinhTon() {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = adjustment("IN", "GR", ApplicationConstants.STATUS_NEW);
        header.setTransType("GR-PO");
        when(repo.findByCompanyIdAndId(137L, header.getId())).thenReturn(Optional.of(header));
        when(repo.getById(137L, header.getId())).thenReturn(Optional.of(InvHeaderDTO.builder()
                .id(header.getId()).transaction("GR").transType("GR-PO").build()));
        when(headerWriter.update(context, header)).thenReturn(header);
        when(invTransactionRepo.findStockCandidatesByHeaderId(137L, header.getId()))
                .thenAnswer(call -> Stream.of());
        InvTransactionService transactionService = mock(InvTransactionService.class);
        when(transactionService.findByHeaderId(context, header.getId())).thenReturn(List.of(
                InvTransaction.builder().id(20L).itemId(1L).siteId(2L).warehouseId(3L).status(5)
                        .unit("KG").quantity(BigDecimal.ONE).build()));
        MdItemExchangeService mdItemExchangeService = mock(MdItemExchangeService.class);
        when(mdItemExchangeService.loadMdItemsWithExchanges(context, Set.of(1L))).thenReturn(Map.of(1L,
                ItemDTO.builder().id(1L).code("ITEM").unit("KG").status(1).build()));
        try (MockedStatic<StaticContextAccessor> accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(InvTransactionService.class))
                    .thenReturn(transactionService);
            accessor.when(() -> StaticContextAccessor.getBean(MdInventoryCatalog.class)).thenReturn(mock(MdInventoryCatalog.class));
            accessor.when(() -> StaticContextAccessor.getBean(MdItemExchangeService.class)).thenReturn(mdItemExchangeService);
            workflow.workflow().start(context, header.getId());
        }
        assertThat(header.getStatus()).isEqualTo(2);
        verify(invTransactionRepo).synchronizeGrPoStatus(ArgumentMatchers.eq(137L),
                ArgumentMatchers.eq(header.getId()), ArgumentMatchers.eq(2), any(),
                ArgumentMatchers.eq("tester"));
        verify(headerWriter, times(1)).update(context, header);
        verifyNoInteractions(itemWarehouseRepo, itemWarehouseAllocationRepo);
    }

    @ParameterizedTest
    @CsvSource({"5,4", "2,4", "2,3"})
    void huyHoacTuChoiGrPoDongBoTrangThaiDong(int previous, int target) {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = adjustment("IN", "GR", previous);
        header.setTransType("GR-PO");
        when(repo.findByCompanyIdAndId(137L, header.getId())).thenReturn(Optional.of(header));
        if (target == 3) {
            when(repo.getById(137L, header.getId())).thenReturn(Optional.of(InvHeaderDTO.builder()
                    .id(header.getId()).transaction("GR").transType("GR-PO").status(previous).build()));
            workflow.finish(context, target, header.getId());
        } else {
            when(invTransactionRepo.findByCompanyIdAndInvHeaderId(137L, header.getId()))
                    .thenAnswer(call -> Stream.of(InvTransaction.builder().id(20L).status(previous).build()));
            workflow.workflow().cancel(context, target,
                    WorkflowRequest.builder().rootId(header.getId()).build());
        }
        assertThat(header.getStatus()).isEqualTo(target);
        verify(invTransactionRepo).synchronizeGrPoStatus(ArgumentMatchers.eq(137L),
                ArgumentMatchers.eq(header.getId()), ArgumentMatchers.eq(target), any(),
                ArgumentMatchers.eq("tester"));
        verifyNoInteractions(itemWarehouseRepo, itemWarehouseAllocationRepo);
    }
}
