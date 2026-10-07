package com.xdp.inv.report.shift_handover;

import com.xdp.inv.report.shift_handover.controller.ShiftHandoverReportController;
import com.xdp.inv.report.shift_handover.dto.*;
import com.xdp.inv.report.shift_handover.service.ShiftHandoverReportService;
import com.xdp.lib.dto.RequestContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.http.MediaType;
import java.time.Instant;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

class ShiftHandoverReportControllerTest {
    private final ShiftHandoverReportService service = mock(ShiftHandoverReportService.class);
    private MockMvc mvc;
    private static final String URL = "/report-v2/shift-handover-report";
    private static final String BODY = """
            {"fromDate":"2026-10-07T06:00:00+07:00","toDate":"2026-10-07T14:00:00+07:00",
             "refHeaderCodes":["AUD-1"],"prdOrdCodes":["LSX-1"]}
            """;

    @BeforeEach
    void setup() {
        mvc = MockMvcBuilders.standaloneSetup(new ShiftHandoverReportController(service)).build();
    }

    @Test
    void bindsTimezoneDefaultsTenantAndReferences() throws Exception {
        when(service.search(any(), any(), anyInt(), anyInt(), any(), anyString())).thenReturn(
                new ShiftHandoverReportResponse(Instant.EPOCH, Instant.EPOCH,
                        List.of(ShiftHandoverReportRow.builder().rowKey("LOT_TRANSACTION:123")
                                .headerId(10L).headerCode("H-10").transactionCode("H-10")
                                .lotTransactionId(123L).invTransactionId(99L).refHeaderCode("AUD-1")
                                .prdOrdCode("LSX-1").build()),
                        new ShiftHandoverReportTotal(null, null, null, null, null, null, null, true), 1, 0, 50, 1));
        mvc.perform(post(URL).header("cid", "100").contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].rowKey").value("LOT_TRANSACTION:123"))
                .andExpect(jsonPath("$.data.content[0].headerId").value(10))
                .andExpect(jsonPath("$.data.content[0].headerCode").value("H-10"))
                .andExpect(jsonPath("$.data.content[0].transactionCode").value("H-10"))
                .andExpect(jsonPath("$.data.content[0].lotTransactionId").value(123))
                .andExpect(jsonPath("$.data.content[0].invTransactionId").value(99))
                .andExpect(jsonPath("$.data.content[0].refHeaderCode").value("AUD-1"))
                .andExpect(jsonPath("$.data.content[0].prdOrdCode").value("LSX-1"));
        var context = ArgumentCaptor.forClass(RequestContext.class);
        var request = ArgumentCaptor.forClass(ShiftHandoverReportRequest.class);
        verify(service).search(context.capture(), request.capture(), eq(0), eq(50),
                eq(ShiftHandoverReportSort.QUANTITY), eq("DESC"));
        assertThat(context.getValue().getCompanyId()).isEqualTo(100L);
        assertThat(context.getValue().getRequester()).isEqualTo("system");
        assertThat(request.getValue().getFromDate()).isEqualTo(Instant.parse("2026-10-06T23:00:00Z"));
        assertThat(request.getValue().getRefHeaderCodes()).containsExactly("AUD-1");
        assertThat(request.getValue().getPrdOrdCodes()).containsExactly("LSX-1");
    }

    @Test
    void rejectsMissingDatesHeaderBodyAndUnknownSort() throws Exception {
        mvc.perform(post(URL).header("cid", "100").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isBadRequest());
        mvc.perform(post(URL).header("cid", "100").contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isBadRequest());
        mvc.perform(post(URL).header("cid", "100").param("sort", "UNKNOWN")
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isBadRequest());
        mvc.perform(post(URL).header("cid", "100").contentType(MediaType.APPLICATION_JSON)
                .content(BODY.replace("2026-10-07T06:00:00+07:00", "2026-10-07T06:00:00")))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }

    @Test
    void legacyAndV2ServicesCanBeRegisteredTogether() {
        var registry = new org.springframework.beans.factory.support.DefaultListableBeanFactory();
        var scanner = new org.springframework.context.annotation.ClassPathBeanDefinitionScanner(registry, false);
        scanner.addIncludeFilter(new org.springframework.core.type.filter.AssignableTypeFilter(
                ShiftHandoverReportService.class));
        scanner.addIncludeFilter(new org.springframework.core.type.filter.AssignableTypeFilter(
                com.xdp.inv.service.report.ShiftHandoverReportService.class));
        scanner.scan("com.xdp.inv.report.shift_handover.service", "com.xdp.inv.service.report");
        assertThat(registry.containsBeanDefinition("shiftHandoverReportV2Service")).isTrue();
        assertThat(registry.containsBeanDefinition("shiftHandoverReportService")).isTrue();
    }

    @Test
    void exportBindsSameRequestAndSort() throws Exception {
        when(service.export(any(), any(), any(), anyString())).thenReturn(List.of());
        mvc.perform(post(URL + "/export").header("cid", "100").header("uid", "tester")
                .param("sort", "TRANSACTION_DATE").param("direction", "ASC")
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isOk());
        verify(service).export(any(), any(), eq(ShiftHandoverReportSort.TRANSACTION_DATE), eq("ASC"));
    }
}
