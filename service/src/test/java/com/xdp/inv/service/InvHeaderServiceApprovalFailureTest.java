package com.xdp.inv.service;

import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.handler.sync_calculation.AbstractCalculationHandler;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.inv.model.InvHeader;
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
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.md.sdk.shared.TransactionTypeSharedService;
import com.xdp.md.sdk.shared.UnitSharedService;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.workflow.sdk.service.WorkflowService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;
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
    @Mock PrdInvRefService prdInvRefService;

    @InjectMocks
    InvHeaderService service;

    @ParameterizedTest
    @ValueSource(strings = {"GR", "TRANSFER"})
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

    @Test
    void transferApprovalCalculatesOnceAndDefersGlUntilCommit() {
        RequestContext context = RequestContext.of(137L, "tester");
        long id = 677134909626882L;
        InvHeaderDTO dto = InvHeaderDTO.builder().id(id).code("TRANSFER-TEST")
                .transaction("TRANSFER").transType("TRANSFER")
                .status(ApplicationConstants.STATUS_PENDING).transDate(Instant.now()).build();
        InvHeader header = InvHeader.builder().id(id).companyId(137L)
                .transaction("TRANSFER").requestSourceType("DIRECT")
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
                verify(factory).calculate(context, "TRANSFER", ApplicationConstants.STATUS_PENDING, dto, true);
                verify(prdInvRefService).recordApproved(context, dto);
                assertThat(dto.getStatus()).isEqualTo(ApplicationConstants.STATUS_APPROVED);
                assertThat(AbstractCalculationHandler.SKIP_GL_SYNC.get()).isNotEqualTo(Boolean.TRUE);
                verifyNoInteractions(integration);
                assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
                TransactionSynchronizationManager.getSynchronizations().getFirst().afterCommit();
                verify(integration).syncErpGL(context, id, Set.of());

                assertThrows(BusinessException.class, () -> ReflectionTestUtils.invokeMethod(service,
                        "finishRequestInTransaction", context, ApplicationConstants.STATUS_APPROVED, id));
                verify(factory, times(1)).calculate(context, "TRANSFER", ApplicationConstants.STATUS_PENDING, dto, true);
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
}
