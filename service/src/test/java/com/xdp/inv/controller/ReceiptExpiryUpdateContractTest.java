package com.xdp.inv.controller;

import com.xdp.inv.dto.request.InvRequest;
import com.xdp.inv.dto.response.InvResponse;
import com.xdp.inv.service.InvHeaderService;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.GlobalExceptionHandler;
import com.xdp.lib.utils.MessageContext;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.context.support.ResourceBundleMessageSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** HTTP/JSON và bộ quy tắc thật; biên lưu DB được thay bằng mock, không ghi dữ liệu dev. */
class ReceiptExpiryUpdateContractTest {

    private static final long HEADER_ID = 698345378380288L;

    @Test
    void updateReturnsCustomerFriendlyItemAndExpectedExpiryDateIn7604() throws Exception {
        try (MockedStatic<MessageContext> messages = vietnameseMessages();
             MockedStatic<StaticContextAccessor> context = errorPrefix()) {
            mvc().perform(put("/inv-header/update/{id}", HEADER_ID)
                            .header("cid", "137").header("uid", "expiry-test")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload("2026-11-25T16:59:59.999Z")))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.code").value("SCM-INV-7604"))
                    .andExpect(jsonPath("$.title").value("Vui lòng kiểm tra hạn sử dụng"))
                    .andExpect(jsonPath("$.message").value(containsString("TPS-000393 - Sữa mè đen")))
                    .andExpect(jsonPath("$.message").value(containsString("30 ngày")))
                    .andExpect(jsonPath("$.message").value(containsString("đến hết ngày 25/11/2026")))
                    .andExpect(jsonPath("$.message").value(containsString("Vui lòng kiểm tra và chọn lại")))
                    .andExpect(jsonPath("$.message").value(not(containsString("expiredAt"))))
                    .andExpect(jsonPath("$.message").value(not(containsString("+07:00"))))
                    .andExpect(jsonPath("$.message").value(not(containsString("{0}"))));
        }
    }

    @Test
    void correctedTimestampPassesTheSameHttpContractAndReceiptRules() throws Exception {
        try (MockedStatic<MessageContext> messages = vietnameseMessages()) {
            mvc().perform(put("/inv-header/update/{id}", HEADER_ID)
                            .header("cid", "137").header("uid", "expiry-test")
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(payload("2026-11-26T00:00:00+07:00")))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.success").value(true));
        }
    }

    private static MockMvc mvc() {
        InvHeaderService service = mock(InvHeaderService.class);
        when(service.updateV2(any(RequestContext.class), eq(HEADER_ID), any(InvRequest.class)))
                .thenAnswer(call -> {
                    InvRequest request = call.getArgument(2);
                    InvTransactionDTO line = request.getItem().getTransactions().getFirst();
                    ItemDTO item = ItemDTO.builder().id(694733501727488L).code("TPS-000393").name("Sữa mè đen")
                            .expiryManaged(true).expiryCalculationMethod("MANUFACTURE_DATE")
                            .expiryDays(30).expiryPolicyVersion(2L).build();
                    ReceiptExpiryPolicy.capture(line, null, item, request.getHeader().getNullableTransDate());
                    ReceiptExpiryPolicy.validateDates(line, request.getHeader().getNullableTransDate(),
                            Instant.parse("2026-10-26T08:00:00Z"));
                    return new InvResponse().buildInfoResponse(request.getHeader(), Map.of());
                });
        return MockMvcBuilders.standaloneSetup(new InvHeaderController(service, null, null, null, null)).build();
    }

    private static MockedStatic<MessageContext> vietnameseMessages() {
        ResourceBundleMessageSource source = new ResourceBundleMessageSource();
        source.setBasename("language/message");
        source.setDefaultEncoding("UTF-8");
        Locale locale = Locale.forLanguageTag("vi");
        MockedStatic<MessageContext> messages = mockStatic(MessageContext.class);
        messages.when(() -> MessageContext.getMessage(anyString(), any(Object[].class)))
                .thenAnswer(call -> source.getMessage(call.getArgument(0), call.getArgument(1),
                        call.getArgument(0), locale));
        messages.when(() -> MessageContext.getMessage(anyString()))
                .thenAnswer(call -> source.getMessage(call.getArgument(0), null, call.getArgument(0), locale));
        return messages;
    }

    private static MockedStatic<StaticContextAccessor> errorPrefix() {
        GlobalExceptionHandler handler = mock(GlobalExceptionHandler.class);
        when(handler.getPrefix()).thenReturn("SCM-INV");
        when(handler.getSeparate()).thenReturn("-");
        MockedStatic<StaticContextAccessor> context = mockStatic(StaticContextAccessor.class);
        context.when(() -> StaticContextAccessor.getBean(GlobalExceptionHandler.class)).thenReturn(handler);
        return context;
    }

    private static String payload(String expiredAt) {
        return """
                {"header":{"id":698345378380288,"code":"GR-PO-2026-10-26-000001",
                  "transaction":"GR","transType":"GR-PO","transCode":"INV-01","type":"IN",
                  "status":5,"transDate":"2026-10-26T14:33:11+07:00","currency":"VND","exchangeRate":1},
                 "item":{"transactions":[{"id":698345378810368,"itemId":694733501727488,
                  "itemCode":"TPS-000393","itemName":"Untrusted name","quantity":10,"unit":"HOP",
                  "manufacturedAt":"2026-10-25T17:00:00Z","expiredAt":"%s"}],"deleteIds":[]}}
                """.formatted(expiredAt);
    }
}
