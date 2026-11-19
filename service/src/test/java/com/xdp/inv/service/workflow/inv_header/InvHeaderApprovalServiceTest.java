package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.service.StockLimitService;
import com.xdp.inv.service.stock.HistoricalStockValidator;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.service.header.InvHeaderDocumentReader;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.header.execution.InvHeaderExecutionService;
import com.xdp.inv.service.header.posting.InvHeaderPostingService;
import com.xdp.inv.wms.service.WmsGiExecutionPolicyService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Kiểm tra service hoàn tất thật: thứ tự release, guard, marker và một điểm ghi cuối.
 */
class InvHeaderApprovalServiceTest {
    private final InvHeaderDocumentReader documents = mock(InvHeaderDocumentReader.class);
    private final InvHeaderExecutionService execution = mock(InvHeaderExecutionService.class);
    private final InvHeaderPostingService posting = mock(InvHeaderPostingService.class);
    private final InvHeaderWorkflowResources resources = mock(InvHeaderWorkflowResources.class);
    private final GrPoRefService grPoRefs = mock(GrPoRefService.class);
    private final InvHeaderWriter writer = mock(InvHeaderWriter.class);
    private final WmsGiExecutionPolicyService policy = mock(WmsGiExecutionPolicyService.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<WmsGiExecutionPolicyService> policies = mock(ObjectProvider.class);
    private final HistoricalStockValidator historicalStock = mock(HistoricalStockValidator.class);
    private final InvHeaderApprovalService service = new InvHeaderApprovalService(documents, execution, posting,
            resources, grPoRefs, writer, policies, historicalStock, mock(StockLimitService.class));
    private final RequestContext context = RequestContext.of(137L, "tester");

    @ParameterizedTest
    @ValueSource(ints = {3, 4})
    void tuChoiHoacHuyHoanNguonVaGhiHeaderCuoiKhongChayRelease(int status) {
        InvHeader header = header("GI", 2);
        InvHeaderDTO dto = dto("GI", 2, "DIRECT");
        when(documents.findInvTransactions(context, 10L)).thenReturn(List.of(InvTransaction.builder().id(11L).build()));
        service.complete(context, status, dto);
        assertThat(dto.getStatus()).isEqualTo(status);
        assertThat(header.getStatus()).isEqualTo(status);
        assertThat(header.getUpdateBy()).isEqualTo(context.getRequester());
        assertThat(header.getModifiedDate()).isEqualTo(context.getRequestTime());
        verify(resources).rollbackGoodsIssueReservation(context, header);
        verify(resources).cancelSerialDraft(context, header);
        verify(resources).synchronizeGrPoTransactionStatus(context, header);
        verify(writer, times(1)).update(context, header);
        verifyNoInteractions(execution, policy, posting, grPoRefs);
    }

    @Test
    void transferDaReleaseVanDuocXetTruocGuardPendingVaKhongDocLaiHeader() {
        InvHeader header = header("TRANSFER", 1);
        header.markWmsTransferExecutionState(InvHeader.WMS_TRANSFER_RELEASED);
        InvHeaderDTO dto = dto("TRANSFER", 1, "WMS_REQUEST");
        when(execution.requiresTransferTask(context, header)).thenReturn(true);
        service.complete(context, 1, dto);
        verify(execution).releaseTransferForExecution(context, header);
        verify(documents, times(1)).findById(context, 10L);
        verifyNoInteractions(posting, resources, writer, policy);
        verifyNoInteractions(historicalStock);
    }

    @ParameterizedTest
    @ValueSource(strings = {"DIRECT", "WMS_REQUEST"})
    void giTuRequestGhiSoConGiTrucTiepReleaseChiDocChinhSachMotLan(String source) {
        header("GI", 2);
        InvHeaderDTO dto = dto("GI", 2, source);
        dto.setTotalAmount(BigDecimal.TEN);
        when(policies.getObject()).thenReturn(policy);
        when(policy.requiresLocalPicking(context, dto)).thenReturn(true);
        service.complete(context, 1, dto);
        if (source.equals("DIRECT")) {
            verify(execution).releaseGoodsIssueForPicking(context, 10L);
            verifyNoInteractions(posting);
        } else {
            assertThat(dto.getStatus()).isEqualTo(1);
            assertThat(dto.getTotalAmount()).isEqualByComparingTo(BigDecimal.TEN);
            assertThat(dto.getData()).containsEntry(InvHeader.WMS_GI_EXECUTION_STATE_KEY, InvHeader.WMS_GI_POSTED);
            verify(posting, times(1)).post(context, dto, 2);
            verify(execution, never()).releaseGoodsIssueForPicking(context, 10L);
        }
        verify(policy, times(1)).requiresLocalPicking(context, dto);
        verify(documents, times(1)).findById(context, 10L);
        verifyNoInteractions(writer, resources);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 3, 4})
    void coreNgoaiPendingKhongGhiSoLanNua(int previousStatus) {
        header("GR", previousStatus);
        InvHeaderDTO dto = dto("GR", previousStatus, "DIRECT");
        assertThatThrownBy(() -> service.complete(context, 1, dto)).isInstanceOf(BusinessException.class);
        assertThat(dto.getStatus()).isEqualTo(previousStatus);
        verifyNoInteractions(posting, writer, resources);
    }

    @Test
    void loiPostingPhaiTruyenNguyenVaKhongGhiHeaderThem() {
        header("GR", 2);
        InvHeaderDTO dto = dto("GR", 2, "DIRECT");
        IllegalStateException failure = new IllegalStateException("calculation failed");
        doThrow(failure).when(posting).post(context, dto, 2);
        assertThatThrownBy(() -> service.complete(context, 1, dto)).isSameAs(failure);
        verify(posting, times(1)).post(context, dto, 2);
        verifyNoInteractions(writer, resources);
    }

    @Test
    void invalidTransferHistoryStopsReleaseBeforeAnyExecutionWrite() {
        InvHeader current = header("TRANSFER", 2);
        when(execution.requiresTransferTask(context, current)).thenReturn(true);
        BusinessException failure = new BusinessException(
                ApplicationConstants.ValidationCode.inv_header_historical_stock_insufficient);
        doThrow(failure).when(historicalStock).validate(eq(context), any(HistoricalStockValidator.Document.class));
        assertThatThrownBy(() -> service.complete(context, 1, dto("TRANSFER", 2, "WMS_REQUEST")))
                .isSameAs(failure);
        verify(execution, never()).releaseTransferForExecution(any(), any());
        verifyNoInteractions(posting, writer, resources);
    }

    private InvHeader header(String transaction, int status) {
        InvHeader header = InvHeader.builder().id(10L).transaction(transaction).status(status).build();
        when(documents.findById(context, 10L)).thenReturn(header);
        return header;
    }

    private InvHeaderDTO dto(String transaction, int status, String source) {
        return InvHeaderDTO.builder().id(10L).transaction(transaction).status(status).requestSourceType(source).build();
    }
}
