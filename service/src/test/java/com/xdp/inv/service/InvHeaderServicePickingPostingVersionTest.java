package com.xdp.inv.service;

import com.xdp.inv.handler.sync_calculation.CalculationHandlerFactory;
import com.xdp.inv.handler.sync_calculation.gi.PickingGICalculationHandler;
import com.xdp.inv.integration.IntegrationService;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.service.header.InvHeaderWorkflowTestFixture;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.support.SupportService;
import com.xdp.inv.wms.operation.service.WmsTaskService;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.Mockito;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class InvHeaderServicePickingPostingVersionTest {
    @Mock
    InvHeaderWriter headerWriter;

    @Mock
    InvHeaderRepo repo;

    @Mock
    EntityManager entityManager;

    @Mock
    SupportService supportService;

    @Mock
    PrdInvRefService prdInvRefService;

    @Mock
    CalculationHandlerFactory calculationHandlerFactory;

    @Mock
    InvAccountingService accountingService;

    @Mock
    LogSyncDataService logService;

    @Mock
    WmsGiExecutionPolicyService executionPolicy;

    @Mock
    WmsTaskService taskService;

    @Mock
    ItemWarehouseAllocationService allocationService;

    @Mock
    IntegrationService integrationService;

    @InjectMocks
    InvHeaderService service;

    InvHeaderWorkflowTestFixture workflow;

    @BeforeEach
    void injectPersistenceContext() {
        ReflectionTestUtils.setField(service, "entityManager", entityManager);
        workflow = InvHeaderWorkflowTestFixture.wire(service, this);
    }

    @ParameterizedTest
    @CsvSource({
            "DIRECT, false, false",
            "DIRECT, true, false",
            "WMS_REQUEST, false, false",
            "DIRECT, false, true",
            "DIRECT, true, true",
            "WMS_REQUEST, false, true"
    })
    void giKhongDungPickingGiuLuongCoreVaBaoLoiTinhTon(
            String sourceType,
            boolean warehouseLogistics,
            boolean calculationFails
    ) {
        RequestContext context = RequestContext.of(137L, "tester");
        long id = 100L;
        InvHeader header = InvHeader.builder()
                .id(id)
                .companyId(context.getCompanyId())
                .code("GI-OTHER-CORE-TEST")
                .transaction("GI")
                .transType("GI-OTHER")
                .requestSourceType(sourceType)
                .status(ApplicationConstants.STATUS_PENDING)
                .version(0L)
                .build();
        InvHeaderDTO dto = InvHeaderDTO.builder()
                .id(id)
                .code(header.getCode())
                .transaction(header.getTransaction())
                .transType(header.getTransType())
                .requestSourceType(sourceType)
                .status(ApplicationConstants.STATUS_PENDING)
                .transDate(Instant.parse("2026-10-16T08:00:00Z"))
                .build();
        WmsConfigService configService = mock(WmsConfigService.class);
        WmsGiExecutionPolicyService policy = new WmsGiExecutionPolicyService(configService);
        when(configService.getWmsConfig(context)).thenReturn(TenantWmsConfig.builder()
                .enableWarehouseLogistics(warehouseLogistics)
                .build());
        when(repo.getById(context.getCompanyId(), id)).thenReturn(Optional.of(dto));
        when(repo.findByCompanyIdAndId(context.getCompanyId(), id))
                .thenReturn(Optional.of(header));
        when(accountingService.getInvAccountByHeader(context, id)).thenReturn(List.of());

        BusinessException calculationFailure = new BusinessException(
                ApplicationConstants.ValidationCode.item_warehouse_validate_not_enough);
        if (calculationFails) {
            when(calculationHandlerFactory.calculateDetails(
                    context, "GI", ApplicationConstants.STATUS_PENDING, dto, true))
                    .thenThrow(calculationFailure);
        } else {
            when(calculationHandlerFactory.calculateDetails(
                    context, "GI", ApplicationConstants.STATUS_PENDING, dto, true))
                    .thenReturn(Map.of());
        }

        try (MockedStatic<StaticContextAccessor> accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(CalculationHandlerFactory.class))
                    .thenReturn(calculationHandlerFactory);
            accessor.when(() -> StaticContextAccessor.getBean(InvAccountingService.class))
                    .thenReturn(accountingService);
            accessor.when(() -> StaticContextAccessor.getBean(LogSyncDataService.class))
                    .thenReturn(logService);
            accessor.when(() -> StaticContextAccessor.getBean(WmsGiExecutionPolicyService.class))
                    .thenReturn(policy);
            accessor.when(() -> StaticContextAccessor.getBean(WmsTaskService.class))
                    .thenReturn(taskService);
            accessor.when(() -> StaticContextAccessor.getBean(ItemWarehouseAllocationService.class))
                    .thenReturn(allocationService);
            accessor.when(() -> StaticContextAccessor.getBean(IntegrationService.class))
                    .thenReturn(integrationService);
            TransactionSynchronizationManager.initSynchronization();
            try {
                if (calculationFails) {
                    assertThatThrownBy(() -> workflow.finish(context, ApplicationConstants.STATUS_APPROVED, id))
                            .isSameAs(calculationFailure);
                    assertThat(TransactionSynchronizationManager.getSynchronizations()).isEmpty();
                    verifyNoInteractions(prdInvRefService, allocationService, integrationService);
                } else {
                    workflow.finish(context, ApplicationConstants.STATUS_APPROVED, id);
                    assertThat(dto.getStatus()).isEqualTo(ApplicationConstants.STATUS_APPROVED);
                    verify(prdInvRefService).recordApproved(context, dto);
                    if (ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                            .equals(sourceType)) {
                        verify(allocationService).completeRequestGI(context, id);
                    } else {
                        verify(allocationService).isDoPickingGoodsIssue(context, id);
                        Mockito.verifyNoMoreInteractions(allocationService);
                    }

                    verifyNoInteractions(integrationService);
                    assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
                    TransactionSynchronizationManager.getSynchronizations().getFirst().afterCommit();
                    verify(integrationService).syncErpGL(context, id, Set.of());

                    assertThatThrownBy(() -> workflow.finish(context, ApplicationConstants.STATUS_APPROVED, id))
                            .isInstanceOf(BusinessException.class);
                }

                verify(calculationHandlerFactory, times(1)).calculateDetails(
                        context, "GI", ApplicationConstants.STATUS_PENDING, dto, true);
                verifyNoInteractions(entityManager, taskService);
                verify(repo, never()).save(header);
                assertThat(header.isPostedGoodsIssue()).isFalse();
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void ghiSoGiPhaiDungTrangThaiVaVersionSauCalculationJdbc(boolean released) {
        RequestContext context = RequestContext.of(137L, "tester");
        long id = 694824659158528L;
        String sourceType = released ? "DIRECT" : "WMS_REQUEST";
        int status = released
                ? ApplicationConstants.STATUS_APPROVED
                : ApplicationConstants.STATUS_PENDING;
        InvHeader header = InvHeader.builder()
                .id(id)
                .companyId(context.getCompanyId())
                .code("GI-OTHER-TEST")
                .transaction("GI")
                .transType("GI-OTHER")
                .requestSourceType(sourceType)
                .status(status)
                .version(0L)
                .data(Map.of("snapshotMarker", "preserved"))
                .build();
        if (released) {
            header.markWmsGiExecutionState(InvHeader.WMS_GI_RELEASED);
        }
        InvHeaderDTO dto = InvHeaderDTO.builder()
                .id(id)
                .code(header.getCode())
                .transaction(header.getTransaction())
                .transType(header.getTransType())
                .requestSourceType(sourceType)
                .status(status)
                .version(0L)
                .transDate(Instant.parse("2026-10-16T08:00:00Z"))
                .build();
        String calculationType = released ? "GI" : PickingGICalculationHandler.TYPE;
        AtomicLong databaseVersion = new AtomicLong();

        when(repo.getById(context.getCompanyId(), id)).thenReturn(Optional.of(dto));
        when(repo.findByCompanyIdAndId(context.getCompanyId(), id))
                .thenReturn(Optional.of(header));
        when(executionPolicy.requiresLocalPicking(context, dto)).thenReturn(true);
        // Cả callback sau Picking cũng lập/kiểm lại tập khóa từ entity như finish-request.
        when(executionPolicy.requiresLocalPicking(context, header)).thenReturn(true);
        when(accountingService.getInvAccountByHeader(context, id)).thenReturn(List.of());
        dto.setData(new LinkedHashMap<>(header.getData()));
        when(calculationHandlerFactory.calculateDetails(
                context, calculationType, ApplicationConstants.STATUS_PENDING, dto, true))
                .thenAnswer(invocation -> {
                    // Calculation không còn ghi header hay tăng version.
                    assertThat(databaseVersion.get()).isZero();
                    return Map.of();
                });
        doAnswer(invocation -> {
            assertThat(dto.getVersion()).isEqualTo(databaseVersion.get());
            assertThat(dto.getStatus()).isEqualTo(ApplicationConstants.STATUS_APPROVED);
            assertThat(dto.getData()).containsEntry(InvHeader.WMS_GI_EXECUTION_STATE_KEY, InvHeader.WMS_GI_POSTED);
            dto.setVersion(databaseVersion.incrementAndGet());
            return null;
        }).when(headerWriter).post(context, dto);
        if (released) {
            when(taskService.isPickingCompletedForGi(context, header.getCode())).thenReturn(true);
        }

        try (MockedStatic<StaticContextAccessor> accessor = mockStatic(StaticContextAccessor.class)) {
            accessor.when(() -> StaticContextAccessor.getBean(CalculationHandlerFactory.class))
                    .thenReturn(calculationHandlerFactory);
            accessor.when(() -> StaticContextAccessor.getBean(InvAccountingService.class))
                    .thenReturn(accountingService);
            accessor.when(() -> StaticContextAccessor.getBean(LogSyncDataService.class))
                    .thenReturn(logService);
            accessor.when(() -> StaticContextAccessor.getBean(WmsGiExecutionPolicyService.class))
                    .thenReturn(executionPolicy);
            accessor.when(() -> StaticContextAccessor.getBean(WmsTaskService.class))
                    .thenReturn(taskService);
            accessor.when(() -> StaticContextAccessor.getBean(ItemWarehouseAllocationService.class))
                    .thenReturn(allocationService);
            accessor.when(() -> StaticContextAccessor.getBean(IntegrationService.class))
                    .thenReturn(integrationService);
            TransactionSynchronizationManager.initSynchronization();
            try {
                if (released) {
                    Boolean posted = workflow.execution().postReleasedGoodsIssueIfReady(context, id);
                    assertThat(posted).isTrue();
                } else {
                    workflow.finish(context, ApplicationConstants.STATUS_APPROVED, id);
                }

                assertThat(dto.getVersion()).isEqualTo(databaseVersion.get());
                assertThat(dto.getStatus()).isEqualTo(ApplicationConstants.STATUS_APPROVED);
                assertThat(dto.getData()).containsEntry(InvHeader.WMS_GI_EXECUTION_STATE_KEY, InvHeader.WMS_GI_POSTED);
                assertThat(dto.getData()).containsEntry("snapshotMarker", "preserved");
                verify(calculationHandlerFactory).calculateDetails(context, calculationType,
                        ApplicationConstants.STATUS_PENDING, dto, true);
                verify(taskService).dispatchPickingForGi(context, id, header.getCode());
                verify(headerWriter).post(context, dto);
                verify(repo, Mockito.never()).save(ArgumentMatchers.any());
                verify(entityManager, Mockito.never()).refresh(ArgumentMatchers.any());
                verifyNoInteractions(integrationService);
                assertThat(TransactionSynchronizationManager.getSynchronizations()).hasSize(1);
            } finally {
                TransactionSynchronizationManager.clearSynchronization();
            }
        }
    }
}
