package com.xdp.inv.service;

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
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.service.inbound.WmsInboundRequestExecutionService;
import com.xdp.inv.wms.request.service.transfer.WmsTransferRequestExecutionService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.request.WorkflowRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.workflow.sdk.service.WorkflowService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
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

    @Mock InvHeaderRepo repo;
    @Mock InvTransactionRepo invTransactionRepo;
    @Mock LotTransactionRepo lotTransactionRepo;
    @Mock ItemWarehouseRepo itemWarehouseRepo;
    @Mock ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    @Mock TransactionTypeMappingService transactionTypeMappingService;
    @Mock WorkflowService workflowService;
    @Mock SupportService supportService;
    @Mock UnitSharedService unitSharedService;
    @Mock TransactionTypeSharedService transactionTypeSharedService;
    @Mock WmsInboundRequestExecutionService inboundRequestExecutionService;
    @Mock WmsTransferRequestExecutionService transferRequestExecutionService;
    @Mock WmsRequestHeaderRepo wmsRequestHeaderRepo;
    @Mock WmsTaskLineRepo wmsTaskLineRepo;
    @Mock RedisLockService redisLockService;
    @Mock TransactionTemplate transactionTemplate;
    @Mock SerialFacade serialFacade;
    @Mock AccountUsageValidator accountUsageValidator;
    @Mock
    PrdInvRefService prdInvRefService;
    @Mock
    GrPoRefService grPoRefService;

    @Mock
    ReceiptExpiryService receiptExpiryService;
    @InjectMocks
    InvHeaderService service;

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
        doThrow(serialFailure).when(calculationHandlerFactory).calculate(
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
                    () -> ReflectionTestUtils.invokeMethod(
                            service,
                            "processSync",
                            context,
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
    @CsvSource({"TRANSFER,DIRECT", "ADJ-IN,AUDIT", "ADJ-OUT,AUDIT", "ADJ-IN,DIRECT", "ADJ-OUT,DIRECT", "ADJ-IN,INVOICE", "ADJ-OUT,INVOICE"})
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
                ReflectionTestUtils.invokeMethod(service, "finishRequestInTransaction",
                        context, ApplicationConstants.STATUS_APPROVED, id);
                verify(factory).calculate(context, transaction, ApplicationConstants.STATUS_PENDING, dto, true);
                verify(prdInvRefService).recordApproved(context, dto);
                assertThat(dto.getStatus()).isEqualTo(ApplicationConstants.STATUS_APPROVED);
                assertThat(AbstractCalculationHandler.SKIP_GL_SYNC.get()).isNotEqualTo(Boolean.TRUE);
                verifyNoInteractions(integration);
                assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
                TransactionSynchronizationManager.getSynchronizations().getFirst().afterCommit();
                verify(integration).syncErpGL(context, id, Set.of());

                assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(service,
                        "finishRequestInTransaction", context, ApplicationConstants.STATUS_APPROVED, id));
                verify(factory, times(1)).calculate(context, transaction, ApplicationConstants.STATUS_PENDING, dto, true);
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
    @CsvSource({"AUDIT,ADJ-IN", "AUDIT,ADJ-OUT", "DIRECT,ADJ-IN", "DIRECT,ADJ-OUT", "INVOICE,ADJ-IN", "INVOICE,ADJ-OUT"})
    void guiDuyetDieuChinhChiChuyenPendingKhongTinhTon(String type, String transaction) {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = adjustment(type, transaction, ApplicationConstants.STATUS_NEW);
        when(repo.findByCompanyIdAndId(137L, header.getId())).thenReturn(Optional.of(header));
        when(repo.save(header)).thenReturn(header);
        when(lotTransactionRepo.findByCompanyIdAndInvHeaderId(137L, header.getId()))
                .thenAnswer(call -> Stream.of(LotTransaction.builder().id(10L).build()));
        if (!type.equals("AUDIT")) {
            when(invTransactionRepo.findByCompanyIdAndInvHeaderId(137L, header.getId()))
                    .thenAnswer(call -> Stream.of(InvTransaction.builder().id(20L).build()));
        }
        InvHeader pending = ReflectionTestUtils.invokeMethod(service, "startRequestInTransaction", context, header.getId());
        assertThat(pending.getStatus()).isEqualTo(ApplicationConstants.STATUS_PENDING);
        verify(serialFacade).prepareForSubmission(context, header);
        verify(workflowService).startRequest(any(), any(), anyString(), anyString(), anyString(), any());
        verifyNoInteractions(itemWarehouseRepo, itemWarehouseAllocationRepo);
        assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(service,
                "startRequestInTransaction", context, header.getId()));
    }

    @ParameterizedTest
    @CsvSource({"AUDIT,ADJ-IN,false", "AUDIT,ADJ-OUT,false", "DIRECT,ADJ-IN,false", "DIRECT,ADJ-OUT,false", "INVOICE,ADJ-IN,false", "INVOICE,ADJ-OUT,false",
            "AUDIT,ADJ-IN,true", "AUDIT,ADJ-OUT,true", "DIRECT,ADJ-IN,true", "DIRECT,ADJ-OUT,true", "INVOICE,ADJ-IN,true", "INVOICE,ADJ-OUT,true"})
    void huyDieuChinhChuaDuyetGiaiSerialKhongDaoTon(String type, String transaction, boolean pending) {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = adjustment(type, transaction, pending ? ApplicationConstants.STATUS_PENDING : ApplicationConstants.STATUS_NEW);
        when(repo.findByCompanyIdAndId(137L, header.getId())).thenReturn(Optional.of(header));
        when(invTransactionRepo.findByCompanyIdAndInvHeaderId(137L, header.getId()))
                .thenAnswer(call -> Stream.of(InvTransaction.builder().id(20L).build()));
        WorkflowRequest request = WorkflowRequest.builder().rootId(header.getId()).build();
        ReflectionTestUtils.invokeMethod(service, "cancelRequestInTransaction", context,
                ApplicationConstants.STATUS_CANCELLED, request);
        assertThat(header.getStatus()).isEqualTo(ApplicationConstants.STATUS_CANCELLED);
        verify(serialFacade).cancel(context, header);
        if (pending) {
            verify(workflowService).cancelRequest(any(), any(), anyString(), anyString());
        } else {
            verifyNoInteractions(workflowService);
        }
        verify(repo).save(header);
        verifyNoInteractions(itemWarehouseRepo, itemWarehouseAllocationRepo);
    }

    @ParameterizedTest
    @CsvSource({"AUDIT,ADJ-IN", "AUDIT,ADJ-OUT", "DIRECT,ADJ-IN", "DIRECT,ADJ-OUT", "INVOICE,ADJ-IN", "INVOICE,ADJ-OUT"})
    void khongDuocHuyTrangThaiADJDaGhiSoMaKhongDaoTon(String type, String transaction) {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = adjustment(type, transaction, ApplicationConstants.STATUS_APPROVED);
        when(repo.findByCompanyIdAndId(137L, header.getId())).thenReturn(Optional.of(header));
        WorkflowRequest request = WorkflowRequest.builder().rootId(header.getId()).build();
        assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(service,
                "cancelRequestInTransaction", context, ApplicationConstants.STATUS_CANCELLED, request));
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
    void guiDuyetGrPoDongBoTrangThaiDongVaKhongTinhTon() {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeader header = adjustment("IN", "GR", ApplicationConstants.STATUS_NEW);
        header.setTransType("GR-PO");
        when(repo.findByCompanyIdAndId(137L, header.getId())).thenReturn(Optional.of(header));
        when(repo.getById(137L, header.getId())).thenReturn(Optional.of(InvHeaderDTO.builder()
                .id(header.getId()).transaction("GR").transType("GR-PO").build()));
        when(repo.save(header)).thenReturn(header);
        when(invTransactionRepo.getInvTransactionDTOsBy(137L, header.getId(), true))
                .thenAnswer(call -> Stream.of());
        InvTransactionService transactionService = mock(InvTransactionService.class);
        when(transactionService.findByHeaderId(context, header.getId())).thenReturn(List.of(
                InvTransaction.builder().id(20L).itemId(1L).siteId(2L).warehouseId(3L).status(5).build()));
        try (MockedStatic<StaticContextAccessor> accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(InvTransactionService.class)).thenReturn(transactionService);
            accessor.when(() -> StaticContextAccessor.getBean(ItemService.class)).thenReturn(mock(ItemService.class));
            ReflectionTestUtils.invokeMethod(service, "startRequestInTransaction", context, header.getId());
        }
        assertThat(header.getStatus()).isEqualTo(2);
        verify(invTransactionRepo).synchronizeGrPoStatus(ArgumentMatchers.eq(137L),
                ArgumentMatchers.eq(header.getId()), ArgumentMatchers.eq(2), any(),
                ArgumentMatchers.eq("tester"));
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
            ReflectionTestUtils.invokeMethod(service, "finishRequestInTransaction", context, target, header.getId());
        } else {
            when(invTransactionRepo.findByCompanyIdAndInvHeaderId(137L, header.getId()))
                    .thenAnswer(call -> Stream.of(InvTransaction.builder().id(20L).status(previous).build()));
            ReflectionTestUtils.invokeMethod(service, "cancelRequestInTransaction", context, target,
                    WorkflowRequest.builder().rootId(header.getId()).build());
        }
        assertThat(header.getStatus()).isEqualTo(target);
        verify(invTransactionRepo).synchronizeGrPoStatus(ArgumentMatchers.eq(137L),
                ArgumentMatchers.eq(header.getId()), ArgumentMatchers.eq(target), any(),
                ArgumentMatchers.eq("tester"));
        verifyNoInteractions(itemWarehouseRepo, itemWarehouseAllocationRepo);
    }
}
