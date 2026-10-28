package com.xdp.inv.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.handler.sync.SyncHandler;
import com.xdp.inv.handler.sync.SyncHandlerFactory;
import com.xdp.inv.repository.LogSyncDataRepo;
import com.xdp.kafka.dto.EventRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import io.vertx.core.json.JsonArray;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.junit.jupiter.api.extension.ExtendWith;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SyncSalesBoundaryTest {
    @Mock private SyncHandlerFactory handlerFactory;
    @Mock private SyncHandler handler;
    @Mock private LogSyncDataRepo logSyncDataRepo;
    @Mock private ObjectMapper objectMapper;
    @InjectMocks private SyncTransactionService service;

    @Test
    void salesDoIsBlockedBeforeRoutingToAnyStockWriter() {
        Object result = service.processSync(event("GI-SO", "GI", "scm-so-service"));
        assertThat(result).isInstanceOf(Map.class);
        verifyNoInteractions(handlerFactory, handler);
        verify(logSyncDataRepo).save(any());
    }

    @ParameterizedTest
    @CsvSource({"SI,GI,scm-so-service", "ODOO,ODOO,scm-so-service", "GI-SO,ODOO,scm-so-service",
            "GI-RET,GI,scm-po-service"})
    void odooAndPurchaseReturnsKeepTheirSyncRoute(String type, String transaction, String application) {
        when(handlerFactory.getHandler(TransactionType.fromValue(type))).thenReturn(handler);
        when(handler.processSync(any(), any(), any(JsonArray.class))).thenReturn(Map.of("status", "success"));
        service.processSync(event(type, transaction, application));
        verify(handler).processSync(any(), any(), any(JsonArray.class));
    }

    private EventRequest<Map<String, Object>> event(String type, String transaction, String application) {
        return EventRequest.<Map<String, Object>>builder().companyId(137L).event("DoHeader").payload(Map.of(
                "header", Map.of("code", "DO-001", "transType", type, "transaction", transaction,
                        "application", application, "syncAuto", true), "transactions", List.of())).build();
    }
}
