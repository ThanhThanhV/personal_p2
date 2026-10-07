package com.xdp.inv.wms.request.service.outbound;

import com.xdp.inv.wms.request.service.outbound.WmsAutomaticPickingService;

import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsAutomaticPickingServiceTest {

    @Mock
    private WmsConfigService configService;
    @Mock
    private ObjectProvider<WmsTaskService> taskServiceProvider;
    @Mock
    private WmsTaskService taskService;

    private WmsAutomaticPickingService service;
    private RequestContext context;
    private WmsRequestHeader request;

    @BeforeEach
    void setUp() {
        service = new WmsAutomaticPickingService(configService, taskServiceProvider);
        context = RequestContext.of(1L, "approver");
        request = WmsRequestHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("REQ-GI-001")
                .type(ApplicationConstants.WmsRequestType.REQ_GI.getCode())
                .createDate(Instant.now())
                .build();
    }

    @Test
    void createsPickingForAutoCreateOutboundApproval() {
        when(configService.getWmsConfig(context, null, request.getCreateDate()))
                .thenReturn(TenantWmsConfig.builder()
                        .enableWarehouseLogistics(true)
                        .pickingCreationMode(ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode())
                        .build());
        when(taskServiceProvider.getObject()).thenReturn(taskService);

        service.ensureAfterApproval(context, request);

        verify(taskService).generatePickingTaskFromRequest(context, "REQ-GI-001");
    }

    @Test
    void leavesPickingManualWhenConfigured() {
        when(configService.getWmsConfig(context, null, request.getCreateDate()))
                .thenReturn(TenantWmsConfig.builder()
                        .enableWarehouseLogistics(true)
                        .pickingCreationMode(ApplicationConstants.PutAwayCreationMode.MANUAL.getCode())
                        .build());

        service.ensureAfterApproval(context, request);

        verify(taskServiceProvider, never()).getObject();
        verifyNoInteractions(taskService);
    }

    @Test
    void doesNotCreatePickingWhenWarehouseLogisticsIsDisabled() {
        when(configService.getWmsConfig(context, null, request.getCreateDate()))
                .thenReturn(TenantWmsConfig.builder()
                        .enableWarehouseLogistics(false)
                        .pickingCreationMode(ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode())
                        .build());

        service.ensureAfterApproval(context, request);

        verifyNoInteractions(taskServiceProvider, taskService);
    }

    @Test
    void propagatesAutoCreateFailureSoApproveCannotReturnFalseSuccess() {
        when(configService.getWmsConfig(context, null, request.getCreateDate()))
                .thenReturn(TenantWmsConfig.builder()
                        .enableWarehouseLogistics(true)
                        .pickingCreationMode(ApplicationConstants.PutAwayCreationMode.AUTO_CREATE.getCode())
                        .build());
        when(taskServiceProvider.getObject()).thenReturn(taskService);
        doThrow(new IllegalStateException("cannot plan picking"))
                .when(taskService)
                .generatePickingTaskFromRequest(context, "REQ-GI-001");

        assertThrows(
                IllegalStateException.class,
                () -> service.ensureAfterApproval(context, request)
        );
    }
}
