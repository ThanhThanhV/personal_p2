package com.xdp.inv.wms.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.TenantWmsConfig;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class WmsGiExecutionPolicyServiceTest {

    @Mock
    private WmsConfigService wmsConfigService;

    private WmsGiExecutionPolicyService service;
    private RequestContext context;

    @BeforeEach
    void setUp() {
        service = new WmsGiExecutionPolicyService(wmsConfigService);
        context = RequestContext.of(1L, "tester");
    }

    @Test
    void usesLocalPickingForWmsRequest() {
        InvHeader header = goodsIssue("scm-so-service");
        header.setRequestSourceType(
                ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
        );

        assertEquals(
                WmsGiExecutionPolicyService.ExecutionMode.LOCAL_WMS,
                service.resolve(header)
        );
    }

    @Test
    void rejectsConflictingModesOnWmsRequestBeforePickingCanBeBypassed() {
        InvHeader header = goodsIssue(null);
        header.setRequestSourceType(
                ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode());

        InvHeaderDTO dto = new InvHeaderDTO();
        dto.setTransaction(ApplicationConstants.TransactionType.GI.getValue());
        dto.setRequestSourceType(
                ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode());

        for (String mode : new String[]{"DIRECT", "EXTERNAL_WMS"}) {
            header.setData(Map.of(WmsGiExecutionPolicyService.EXECUTION_MODE_KEY, mode));
            dto.setData(Map.of(WmsGiExecutionPolicyService.EXECUTION_MODE_KEY, mode));
            assertThrows(BusinessException.class, () -> service.resolve(header));
            assertThrows(BusinessException.class, () -> service.resolve(dto));
        }
    }

    @Test
    void acceptsMatchingLocalModeOnWmsRequest() {
        InvHeader header = goodsIssue(null);
        header.setRequestSourceType(
                ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode());
        header.setData(Map.of(WmsGiExecutionPolicyService.EXECUTION_MODE_KEY, "LOCAL_WMS"));

        assertEquals(WmsGiExecutionPolicyService.ExecutionMode.LOCAL_WMS,
                service.resolve(header));
    }

    @Test
    void keepsIntegratedGoodsIssueDirectByDefault() {
        InvHeader header = goodsIssue("scm-po-service");
        header.setTransType(ApplicationConstants.TransactionType.GI_RET.getValue());

        assertEquals(
                WmsGiExecutionPolicyService.ExecutionMode.DIRECT,
                service.resolve(header)
        );
    }

    @Test
    void allowsIntegratedReturnToOptIntoLocalPicking() {
        InvHeader header = goodsIssue("scm-po-service");
        header.setTransType(ApplicationConstants.TransactionType.GI_RET.getValue());
        header.setData(Map.of(
                WmsGiExecutionPolicyService.EXECUTION_MODE_KEY,
                WmsGiExecutionPolicyService.ExecutionMode.LOCAL_WMS.name()
        ));

        assertEquals(
                WmsGiExecutionPolicyService.ExecutionMode.LOCAL_WMS,
                service.resolve(header)
        );
    }

    @Test
    void documentCancelNeverRequiresPicking() {
        InvHeader header = goodsIssue(null);
        header.setRefType(ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue());

        assertEquals(
                WmsGiExecutionPolicyService.ExecutionMode.REVERSAL,
                service.resolve(header)
        );
    }

    @Test
    void rejectsInvalidOrForgedExecutionMode() {
        InvHeader invalid = goodsIssue("scm-po-service");
        invalid.setData(Map.of(
                WmsGiExecutionPolicyService.EXECUTION_MODE_KEY,
                "LOCAL_WSM"
        ));
        assertThrows(BusinessException.class, () -> service.resolve(invalid));

        InvHeader forgedReversal = goodsIssue("scm-po-service");
        forgedReversal.setData(Map.of(
                WmsGiExecutionPolicyService.EXECUTION_MODE_KEY,
                WmsGiExecutionPolicyService.ExecutionMode.REVERSAL.name()
        ));
        assertThrows(BusinessException.class, () -> service.resolve(forgedReversal));
    }

    @Test
    void directGoodsIssueDoesNotRequirePickingWithoutWmsReference() {
        InvHeader header = goodsIssue(null);

        when(wmsConfigService.getWmsConfig(context))
                .thenReturn(TenantWmsConfig.builder()
                        .enableWarehouseLogistics(true)
                        .build());
        assertFalse(service.requiresLocalPicking(context, header));
    }

    @Test
    void usesDocumentSnapshotInsteadOfCurrentTenantProfile() {
        InvHeader header = goodsIssue(null);
        header.setRequestSourceType(
                ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
        );
        header.setDocumentDate(Instant.parse("2026-12-20T00:00:00Z"));
        header.setData(Map.of(
                WmsConfigService.SNAPSHOT_KEY,
                Map.of("version", "WMS-2026")
        ));
        TenantWmsConfig snapshotted = TenantWmsConfig.builder()
                .version("WMS-2026")
                .enableWarehouseLogistics(true)
                .build();
        when(wmsConfigService.getWmsConfig(
                context,
                header.getData(),
                header.getDocumentDate()
        )).thenReturn(snapshotted);

        assertTrue(service.requiresLocalPicking(context, header));
    }

    private InvHeader goodsIssue(String application) {
        return InvHeader.builder()
                .id(10L)
                .companyId(1L)
                .code("GI-001")
                .transaction(ApplicationConstants.TransactionType.GI.getValue())
                .application(application)
                .status(ApplicationConstants.STATUS_PENDING)
                .build();
    }
}
