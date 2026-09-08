package com.xdp.inv.service;

import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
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
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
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
    @Mock SerialService serialService;
    @Mock AccountUsageValidator accountUsageValidator;

    @InjectMocks
    InvHeaderService service;

    @Test
    void loiKyThuatKhiPheDuyetGrPhaiDuocNemLai() {
        RequestContext context = RequestContext.of(137L, "tester");
        InvHeaderDTO header = InvHeaderDTO.builder()
                .id(677134909626880L)
                .code("GR-TEST-001")
                .transaction(ApplicationConstants.TransactionType.GR.getValue())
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
        }
    }
}
