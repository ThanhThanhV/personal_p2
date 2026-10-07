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
    private static final String URL = "/report-v2/shift-handover";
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
    @Test
    void bindsMultipleHierarchyFiltersAndReturnsCodeNameColumns() throws Exception {
        var row = ShiftHandoverReportRow.builder().siteCode("S1").siteName("Nhà máy 1")
                .warehouseCode("W1").warehouseName("Kho 1")
                .zoneId(1L).zoneCode("Z1").zoneName("Khu 1")
                .rackId(2L).rackCode("K1").rackName("Kệ 1")
                .rowId(3L).rowCode("R1").rowName("Hàng 1")
                .cellId(3L).cellCode("R1").cellName("Hàng 1")
                .itemCode("I1").itemName("Vật tư 1").refHeaderCode("AUD-1").status(1).build();
        when(service.search(any(), any(), anyInt(), anyInt(), any(), anyString())).thenReturn(
                new ShiftHandoverReportResponse(Instant.EPOCH, Instant.EPOCH, List.of(row),
                        new ShiftHandoverReportTotal(null, null, null, null, null, null, null, true), 1, 0, 50, 1));
        mvc.perform(post(URL).header("cid", "100").contentType(MediaType.APPLICATION_JSON)
                .content(BODY.replace("\"refHeaderCodes\"", "\"zoneIds\":[1,2],\"rackIds\":[3,4],\"rowCodes\":[\"R1\",\"R2\"],\"cellIds\":[3,4],\"cellCodes\":[\"R1\",\"R2\"],\"statuses\":[1],\"refHeaderCodes\"")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].siteCode").value("S1"))
                .andExpect(jsonPath("$.data.content[0].siteName").value("Nhà máy 1"))
                .andExpect(jsonPath("$.data.content[0].warehouseCode").value("W1"))
                .andExpect(jsonPath("$.data.content[0].warehouseName").value("Kho 1"))
                .andExpect(jsonPath("$.data.content[0].itemCode").value("I1"))
                .andExpect(jsonPath("$.data.content[0].itemName").value("Vật tư 1"))
                .andExpect(jsonPath("$.data.content[0].cellCode").value("R1"))
                .andExpect(jsonPath("$.data.content[0].cellName").value("Hàng 1"))
                .andExpect(jsonPath("$.data.content[0].refHeaderCode").value("AUD-1"))
                .andExpect(jsonPath("$.data.content[0].zoneCode").value("Z1"))
                .andExpect(jsonPath("$.data.content[0].zoneName").value("Khu 1"))
                .andExpect(jsonPath("$.data.content[0].rackCode").value("K1"))
                .andExpect(jsonPath("$.data.content[0].rackName").value("Kệ 1"))
                .andExpect(jsonPath("$.data.content[0].rowCode").value("R1"))
                .andExpect(jsonPath("$.data.content[0].rowName").value("Hàng 1"))
                .andExpect(jsonPath("$.data.content[0].status").value(1));
        var request = ArgumentCaptor.forClass(ShiftHandoverReportRequest.class);
        verify(service).search(any(), request.capture(), eq(0), eq(50), any(), anyString());
        assertThat(request.getValue().getZoneIds()).containsExactly(1L, 2L);
        assertThat(request.getValue().getRackIds()).containsExactly(3L, 4L);
        assertThat(request.getValue().getRowCodes()).containsExactly("R1", "R2");
        assertThat(request.getValue().getCellIds()).containsExactly(3L, 4L);
        assertThat(request.getValue().getCellCodes()).containsExactly("R1", "R2");
        assertThat(request.getValue().getStatuses()).containsExactly(1);
    }

    @Test
    void locationOptionsSupportsAllThreeLevelsAndMultipleParents() throws Exception {
        when(service.locationOptions(any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(org.springframework.data.domain.Page.empty(org.springframework.data.domain.PageRequest.of(0, 50)));
        for (var level : ShiftHandoverLocationLevel.values()) {
            mvc.perform(post(URL + "/options/" + level).header("cid", "100")
                    .contentType(MediaType.APPLICATION_JSON)
                    .content("{\"warehouseIds\":[10,11],\"zoneIds\":[1,2],\"rackIds\":[3,4]}"))
                    .andExpect(status().isOk());
            var request = ArgumentCaptor.forClass(ShiftHandoverLocationOptionsRequest.class);
            verify(service).locationOptions(any(), eq(level), request.capture(), eq(0), eq(50));
            assertThat(request.getValue().getWarehouseIds()).containsExactly(10L, 11L);
            assertThat(request.getValue().getZoneIds()).containsExactly(1L, 2L);
            assertThat(request.getValue().getRackIds()).containsExactly(3L, 4L);
        }
        mvc.perform(post(URL + "/options/INVALID").header("cid", "100")
                .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isBadRequest());
    }

}
