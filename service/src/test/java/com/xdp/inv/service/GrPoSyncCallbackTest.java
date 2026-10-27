package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.handler.sync.SyncHandler;
import com.xdp.inv.handler.sync.SyncHandlerFactory;
import com.xdp.inv.model.LogSyncData;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.LogSyncDataRepo;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_po.sdk.api.SharedGrHeaderAPI;
import io.vertx.core.json.JsonArray;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import java.util.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class GrPoSyncCallbackTest {
    @Mock EventRequest<Map<String, Object>> record;
    @Mock SyncHandler handler;
    @Mock InvHeaderRepo headers;
    @Mock LogSyncDataRepo logs;
    @Mock SharedGrHeaderAPI po;
    SyncTransactionService service;

    @BeforeEach void setup() {
        when(handler.getTypes()).thenReturn(List.of(ApplicationConstants.TransactionType.GR_PO));
        service = new SyncTransactionService(new SyncHandlerFactory(List.of(handler)), headers, logs, new ObjectMapper(), po, org.mockito.Mockito.mock(com.xdp.inv.service.header.InvHeaderWriter.class), org.mockito.Mockito.mock(org.springframework.transaction.support.TransactionTemplate.class));
        when(record.getCompanyId()).thenReturn(137L);
        when(record.getPayload()).thenReturn(Map.of("header", Map.of("code", "GR-1", "transType", "GR-PO", "syncAuto", false), "transactions", List.of()));
    }

    @Test void responseLoiPhaiCallbackFalseVaLogError() {
        when(handler.processSync(any(RequestContext.class), any(InvHeaderDTO.class), any(JsonArray.class)))
                .thenReturn(new HashMap<>(Map.of("status", "error")));
        service.processSync(record);
        verify(po).updateInventorySync(argThat(c -> c.getCompanyId().equals(137L)), eq("GR-1"), eq(false));
        verify(logs).save(argThat((LogSyncData log) -> "ERROR".equals(log.getState())));
    }

    @Test void exceptionPheDuyetPhaiCallbackFalse() {
        when(handler.processSync(any(RequestContext.class), any(InvHeaderDTO.class), any(JsonArray.class)))
                .thenThrow(new IllegalStateException("approval failed"));
        service.processSync(record);
        verify(po).updateInventorySync(any(), eq("GR-1"), eq(false));
    }

    @Test void dongBoDaDuyetThanhCongCallbackTrue() {
        when(handler.processSync(any(RequestContext.class), any(InvHeaderDTO.class), any(JsonArray.class)))
                .thenAnswer(call -> {
                    InvHeaderDTO header = call.getArgument(1);
                    header.setStatus(ApplicationConstants.STATUS_APPROVED);
                    return new HashMap<>(Map.of("status", "success"));
                });
        service.processSync(record);
        verify(po).updateInventorySync(any(), eq("GR-1"), eq(true));
    }

    @Test void nhanNhapThanhCongVanCallbackFalse() {
        when(handler.processSync(any(RequestContext.class), any(InvHeaderDTO.class), any(JsonArray.class)))
                .thenAnswer(call -> {
                    InvHeaderDTO header = call.getArgument(1);
                    header.setStatus(ApplicationConstants.STATUS_NEW);
                    return new HashMap<>(Map.of("status", "success"));
                });
        service.processSync(record);
        verify(po).updateInventorySync(any(), eq("GR-1"), eq(false));
        verify(logs).save(argThat((LogSyncData log) -> "SUCCESS".equals(log.getState())));
    }

    @Test void callbackLoiPhaiDanhDauFalseVaChoPhepGuiLai() {
        when(handler.processSync(any(RequestContext.class), any(InvHeaderDTO.class), any(JsonArray.class)))
                .thenAnswer(call -> {
                    InvHeaderDTO header = call.getArgument(1);
                    header.setStatus(ApplicationConstants.STATUS_APPROVED);
                    return new HashMap<>(Map.of("status", "success"));
                });
        doThrow(new IllegalStateException("callback unavailable"))
                .doNothing().when(po).updateInventorySync(any(), eq("GR-1"), eq(true));

        service.processSync(record);
        service.processSync(record);

        verify(po, times(2)).updateInventorySync(any(), eq("GR-1"), eq(true));
        verify(po).updateInventorySync(any(), eq("GR-1"), eq(false));
        verify(logs).save(argThat((LogSyncData log) -> "ERROR".equals(log.getState())));
        verify(logs).save(argThat((LogSyncData log) -> "SUCCESS".equals(log.getState())));
    }

    @Test void payloadSaiNgayPhaiCallbackFalseTruocKhiVaoHandler() {
        when(record.getPayload()).thenReturn(Map.of("header", Map.of(
                "code", "GR-1", "transType", "GR-PO", "syncAuto", true, "transDate", "invalid-date"),
                "transactions", List.of()));

        service.processSync(record);

        verify(handler, never()).processSync(any(RequestContext.class), any(InvHeaderDTO.class), any(JsonArray.class));
        verify(po).updateInventorySync(any(), eq("GR-1"), eq(false));
        verify(logs).save(argThat((LogSyncData log) -> "ERROR".equals(log.getState())));
    }

    @Test void payloadThieuHeaderKhongDuocGhiLogDbThieuDinhDanh() {
        when(record.getPayload()).thenReturn(Map.of("transactions", List.of()));

        service.processSync(record);

        verify(handler, never()).processSync(any(RequestContext.class), any(InvHeaderDTO.class), any(JsonArray.class));
        verifyNoInteractions(po, logs);
    }
}
