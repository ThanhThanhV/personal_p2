package com.xdp.inv.handler.sync.gr;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.handler.sync.SyncHandlerFactory;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LogSyncDataRepo;
import com.xdp.inv.service.GrPoRefService;
import com.xdp.inv.service.SyncTransactionService;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import io.vertx.core.json.JsonArray;
import io.vertx.core.json.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Map;
import java.util.Optional;
import java.util.List;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Retry khong ghi de nhap da sua, khong tinh ton hoac ghi usage lan hai. */
class GrPoSyncIdempotencyTest {
    private final RequestContext context = RequestContext.of(137L, "test");
    private final GrPoRefService references = mock(GrPoRefService.class);
    private final InvHeaderRepo headers = mock(InvHeaderRepo.class);
    private final GrSyncHandler handler = new GrSyncHandler(references);

    private InvHeaderDTO payload() {
        ReflectionTestUtils.setField(handler, "invHeaderRepo", headers);
        return InvHeaderDTO.builder().id(99L).code("GR-1")
                .transType(TransactionType.GR_PO.getValue()).syncAuto(true).build();
    }

    private InvHeader receipt(int status) {
        return InvHeader.builder().id(1L).companyId(137L).code("GR-1")
                .transType(TransactionType.GR_PO.getValue()).status(status)
                .application(Application.scm_po_service.getValue())
                .data(Map.of(GR_PO_SOURCE_CODE, "GR-1", GR_PO_SYNC_AUTO, false)).build();
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 2, 3, 5})
    void retryKiemTraSauKhoaVaGiuNguyenPhieuHienTai(int status) {
        InvHeaderDTO incoming = payload();
        InvHeader stored = receipt(status);
        when(headers.findByCompanyIdAndCode(137L, "GR-1")).thenReturn(Optional.of(stored));
        when(references.sourceCode(stored)).thenReturn("GR-1");

        // Khong can master data hay repository ghi: retry dung truoc copyHeader.
        for (int retry = 0; retry < 2; retry++) {
            assertThat(handler.processSync(context, incoming, new JsonArray().add(new JsonObject())))
                    .containsEntry("status", "success");
        }

        assertThat(incoming.getId()).isEqualTo(99L);
        assertThat(incoming.getStatus()).isEqualTo(status);
        assertThat(stored.getData()).containsEntry(GR_PO_SYNC_AUTO, false);
        org.mockito.InOrder order = inOrder(references, headers);
        for (int retry = 0; retry < 2; retry++) {
            order.verify(references).lock(context);
            order.verify(headers).findByCompanyIdAndCode(137L, "GR-1");
            order.verify(references).sourceCode(stored);
        }
        verifyNoMoreInteractions(headers, references);
    }

    @Test
    void phieuDaHuyKhongDuocRetryThanhCongHoacTaoLai() {
        InvHeaderDTO incoming = payload();
        InvHeader stored = receipt(STATUS_APPROVED);
        stored.setCanceled(true);
        when(headers.findByCompanyIdAndCode(137L, "GR-1")).thenReturn(Optional.of(stored));
        when(references.sourceCode(stored)).thenReturn("GR-1");

        assertThatThrownBy(() -> handler.processSync(context, incoming, new JsonArray().add(new JsonObject())))
                .isInstanceOf(BusinessException.class);
        assertThat(incoming.getId()).isEqualTo(99L);
    }

    @Test
    void trungMaKhacNguonPhaiBaoLoi() {
        InvHeaderDTO incoming = payload();
        InvHeader stored = receipt(STATUS_NEW);
        when(headers.findByCompanyIdAndCode(137L, "GR-1")).thenReturn(Optional.of(stored));
        when(references.sourceCode(stored)).thenReturn("GR-OTHER");

        assertThatThrownBy(() -> handler.processSync(context, incoming, new JsonArray().add(new JsonObject())))
                .isInstanceOf(BusinessException.class);
        assertThat(incoming.getId()).isEqualTo(99L);
    }

    @Test
    void phieuInactiveKhongDuocBaoDongBoThanhCong() {
        InvHeaderDTO incoming = payload();
        InvHeader stored = receipt(STATUS_INACTIVE);
        when(headers.findByCompanyIdAndCode(137L, "GR-1")).thenReturn(Optional.of(stored));
        when(references.sourceCode(stored)).thenReturn("GR-1");

        assertThatThrownBy(() -> handler.processSync(context, incoming, new JsonArray().add(new JsonObject())))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void runtimeNhanLapPhieuDaDuyetKhongCallbackFalse() {
        ReflectionTestUtils.setField(handler, "invHeaderRepo", headers);
        InvHeader stored = receipt(STATUS_APPROVED);
        when(headers.findByCompanyIdAndCode(137L, "GR-1")).thenReturn(Optional.of(stored));
        when(references.sourceCode(stored)).thenReturn("GR-1");
        SharedGrHeaderAPI po = mock(SharedGrHeaderAPI.class);
        SyncTransactionService runtime = new SyncTransactionService(
                new SyncHandlerFactory(List.of(handler)), headers, mock(LogSyncDataRepo.class),
                new ObjectMapper(), po, org.mockito.Mockito.mock(com.xdp.inv.service.header.InvHeaderWriter.class), org.mockito.Mockito.mock(org.springframework.transaction.support.TransactionTemplate.class));
        EventRequest<Map<String, Object>> record = mock();
        when(record.getCompanyId()).thenReturn(137L);
        when(record.getPayload()).thenReturn(Map.of(
                "header", Map.of("code", "GR-1", "transType", "GR-PO", "syncAuto", true),
                "transactions", List.of(Map.of("id", 10L))));

        runtime.processSync(record);
        runtime.processSync(record);

        verify(po, times(2)).updateInventorySync(any(), eq("GR-1"), eq(true));
        verify(po, never()).updateInventorySync(any(), eq("GR-1"), eq(false));
        verify(headers, never()).findByCompanyIdAndApplicationAndCode(any(), any(), any());
    }
}
