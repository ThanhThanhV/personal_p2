package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.execution.InvHeaderExecutionService;
import com.xdp.inv.service.workflow.inv_header.handler.*;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class InvHeaderCompletionHandlerFactoryTest {
    final InvHeaderDocumentReader documents = mock(InvHeaderDocumentReader.class);
    final InvHeaderExecutionService execution = mock(InvHeaderExecutionService.class);
    final InvHeaderPostingHandler posting = mock(InvHeaderPostingHandler.class);
    final GoodsIssueReleaseHandler gi = mock(GoodsIssueReleaseHandler.class);
    final TransferReleaseHandler transfer = mock(TransferReleaseHandler.class);
    final InvHeaderNonApprovalHandler rejected = mock(InvHeaderNonApprovalHandler.class);
    final WmsGiExecutionPolicyService policy = mock(WmsGiExecutionPolicyService.class);
    @SuppressWarnings("unchecked")
    final ObjectProvider<WmsGiExecutionPolicyService> policies = mock(ObjectProvider.class);
    final InvHeaderCompletionHandlerFactory factory = new InvHeaderCompletionHandlerFactory(
            documents, execution, posting, gi, transfer, rejected, policies);
    final RequestContext context = RequestContext.of(137L, "tester");

    @ParameterizedTest
    @ValueSource(ints = {3, 4})
    void tuChoiHoacHuyKhongBiChonNhamSangNhanhRelease(int status) {
        InvHeaderDTO dto = InvHeaderDTO.builder().id(10L).transaction("GI").build();
        assertThat(factory.select(context, status, dto)).isSameAs(rejected);
        verifyNoInteractions(documents, execution, policy, posting, gi, transfer);
    }

    @Test
    void transferDaReleaseVanDuocChonTruocGuardPendingVaKhongDocLaiHeader() {
        InvHeader header = InvHeader.builder().id(10L).transaction("TRANSFER").status(1).build();
        header.markWmsTransferExecutionState(InvHeader.WMS_TRANSFER_RELEASED);
        InvHeaderDTO dto = InvHeaderDTO.builder().id(10L).transaction("TRANSFER").status(1).build();
        when(documents.findById(context, 10L)).thenReturn(header);
        when(execution.requiresTransferTask(context, header)).thenReturn(true);
        factory.select(context, 1, dto).complete(context, 1, dto);
        verify(transfer).release(context, header);
        verify(documents, times(1)).findById(context, 10L);
        verifyNoInteractions(posting, gi, rejected, policy);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DIRECT", "WMS_REQUEST"})
    void giTuRequestDiGhiSoConGiTrucTiepDiRelease(String source) {
        InvHeader header = InvHeader.builder().id(10L).transaction("GI").build();
        InvHeaderDTO dto = InvHeaderDTO.builder().id(10L).transaction("GI").requestSourceType(source).build();
        when(documents.findById(context, 10L)).thenReturn(header);
        when(policies.getObject()).thenReturn(policy);
        when(policy.requiresLocalPicking(context, dto)).thenReturn(true);
        assertThat(factory.select(context, 1, dto)).isSameAs(source.equals("DIRECT") ? gi : posting);
    }
}
