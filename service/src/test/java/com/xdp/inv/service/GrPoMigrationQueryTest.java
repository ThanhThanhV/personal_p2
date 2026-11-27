package com.xdp.inv.service;

import com.xdp.inv.controller.InvHeaderController;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.repository.InvHeaderRepo;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Kiểm tra lookup theo company/mã, dữ liệu rỗng và contract API, không dùng database thật.
 */
class GrPoMigrationQueryTest {
    private final InvHeaderRepo localHeaders = mock(InvHeaderRepo.class);
    private final GrPoRefQueryService service = new GrPoRefQueryService(localHeaders, null, null, null, null, null);

    @Test
    void lookupTrimsCodesAndUsesExistingCompanyScopedRepository() {
        when(localHeaders.findAllByCompanyIdAndCodeIn(137L, Set.of("GR-1", "GR-2")))
                .thenReturn(List.of(InvHeader.builder().code("GR-1").build()));
        assertThat(service.existingSources(137L, Set.of(" GR-1 ", "GR-2"))).containsExactly("GR-1");
        verify(localHeaders).findAllByCompanyIdAndCodeIn(137L, Set.of("GR-1", "GR-2"));
    }

    @Test
    void returnsEmptyWhenNoInventoryHeaderHasTheRequestedCodes() {
        when(localHeaders.findAllByCompanyIdAndCodeIn(137L, Set.of("MISSING"))).thenReturn(List.of());
        assertThat(service.existingSources(137L, Set.of("MISSING"))).isEmpty();
    }

    @Test
    void invalidCompanyOrCodesFailBeforeQuery() {
        assertThatThrownBy(() -> service.existingSources(null, Set.of("GR-1"))).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> service.existingSources(0L, Set.of("GR-1"))).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> service.existingSources(137L, null)).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> service.existingSources(137L, Set.of())).isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> service.existingSources(137L, Set.of(" "))).isInstanceOf(RuntimeException.class);
        verifyNoInteractions(localHeaders);
    }

    @Test
    void queryFailureIsPropagatedRatherThanReportedAsMissingReceipt() {
        when(localHeaders.findAllByCompanyIdAndCodeIn(137L, Set.of("GR-1")))
                .thenThrow(new IllegalStateException("query failed"));
        assertThatThrownBy(() -> service.existingSources(137L, Set.of("GR-1"))).hasMessage("query failed");
    }

    @Test
    void endpointPassesCompanyAndCodesToServiceUsingExistingRoute() throws Exception {
        GrPoRefQueryService queries = mock(GrPoRefQueryService.class);
        when(queries.existingSources(137L, Set.of("GR-1"))).thenReturn(Set.of("GR-1"));
        InvHeaderController controller = new InvHeaderController(null, null, null, null, null) {
            @Override
            protected GrPoRefQueryService migrationGrPoQueries() {
                return queries;
            }
        };
        MockMvc mvc = MockMvcBuilders.standaloneSetup(controller).build();
        mvc.perform(post("/inv-header/codes/existing").header("cid", "137")
                        .contentType(MediaType.APPLICATION_JSON).content("[\"GR-1\"]"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0]").value("GR-1"));
        verify(queries).existingSources(137L, Set.of("GR-1"));
    }
}
