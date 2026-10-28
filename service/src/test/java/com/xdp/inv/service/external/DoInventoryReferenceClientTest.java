package com.xdp.inv.service.external;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_so.sdk.dto.DoTransactionDTO;
import com.xdp.scm_so.sdk.dto.RefUsageSoDTO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class DoInventoryReferenceClientTest {
    private MockRestServiceServer server;
    private DoInventoryReferenceClient client;
    private final RequestContext context = RequestContext.of(137L, "tester");

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new DoInventoryReferenceClient(builder.build());
        ReflectionTestUtils.setField(client, "baseUrl", "http://sales.test");
        ReflectionTestUtils.setField(client, "serviceKey", "test-key");
    }

    @Test
    void mapsApprovedDoEnvelopeAndPropagatesTenantHeaders() {
        server.expect(requestTo("http://sales.test/do-transaction/list-by/for-inv"))
                .andExpect(method(HttpMethod.POST)).andExpect(header("cid", "137"))
                .andExpect(header("uid", "tester")).andExpect(header("key", "test-key"))
                .andRespond(withSuccess(
                        "{\"code\":\"0\",\"data\":[{\"id\":200,\"code\":\"DO-001-1\",\"quantity\":100}]}",
                        MediaType.APPLICATION_JSON));
        assertThat(client.getApprovedDoLinesForInventory(context, Set.of(200L))).singleElement()
                .satisfies(line -> assertThat(line.getCode()).isEqualTo("DO-001-1"));
        server.verify();
    }

    @Test
    void referenceLookupDoesNotReadTheSameDoAgainByCode() {
        server.expect(requestTo("http://sales.test/do-transaction/get-by-ids"))
                .andExpect(content().json("[200]"))
                .andRespond(withSuccess("{\"code\":\"0\",\"data\":[{\"id\":200,\"code\":\"DO-001-1\"}]}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.getDoLinesForReference(context, Set.of(200L), Set.of("DO-001-1")))
                .extracting(DoTransactionDTO::getId).containsExactly(200L);
        server.verify();
    }

    @Test
    void referenceLookupBatchesOnlyUnresolvedCodesAndKeepsContradictoryReferencesVisible() {
        server.expect(requestTo("http://sales.test/do-transaction/get-by-ids"))
                .andRespond(withSuccess("{\"code\":\"0\",\"data\":[{\"id\":200,\"code\":\"DO-001-1\"}]}",
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://sales.test/do-transaction/get-by-codes"))
                .andExpect(content().json("[\"DO-002-1\",\"DO-003-1\"]"))
                .andRespond(withSuccess("""
                        {"code":"0","data":[{"id":300,"code":"DO-002-1"},{"id":400,"code":"DO-003-1"}]}
                        """, MediaType.APPLICATION_JSON));

        assertThat(client.getDoLinesForReference(context, Set.of(200L),
                Set.of("DO-001-1", "DO-002-1", "DO-003-1")))
                .extracting(DoTransactionDTO::getId).containsExactly(200L, 300L, 400L);
        server.verify();
    }

    @Test
    void emptyReferenceBatchDoesNotSendHttpRequests() {
        assertThat(client.getDoLinesForReference(context, Set.of(), Set.of())).isEmpty();
        assertThat(client.getApprovedDoLinesForInventory(context, Set.of())).isEmpty();
        server.verify();
    }

    @Test
    void emptyApprovedRowsRemainAnEmptyList() {
        server.expect(requestTo("http://sales.test/do-transaction/list-by/for-inv"))
                .andRespond(withSuccess("{\"code\":\"0\",\"data\":[]}", MediaType.APPLICATION_JSON));
        assertThat(client.getApprovedDoLinesForInventory(context, Set.of(200L))).isEmpty();
    }

    @Test
    void unavailableSalesServiceStopsTheOperation() {
        server.expect(requestTo("http://sales.test/do-transaction/get-by-ids"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        assertThatThrownBy(() -> client.getDoLinesByIds(context, Set.of(200L)))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("8670"));
    }

    @Test
    void failedEnvelopeIsNotInterpretedAsUnreservedSalesOrder() {
        server.expect(requestTo("http://sales.test/so-header/get-by-codes"))
                .andRespond(withSuccess("{\"code\":\"0\",\"data\":null}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.getSoHeadersByCodes(context, Set.of("SO-001")))
                .isInstanceOfSatisfying(BusinessException.class,
                        failure -> assertThat(failure.getCode()).isEqualTo("8670"));
    }

    @Test
    void businessErrorInHttp200DoesNotReportSuccessfulUsageRecording() {
        server.expect(requestTo("http://sales.test/ref-usage/inventory/record"))
                .andRespond(withSuccess("{\"code\":\"9302\",\"message\":\"DO-001 HH-001 remaining 5 requested 10\"}",
                        MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.recordDoGiUsages(context, List.of(new RefUsageSoDTO())))
                .isInstanceOfSatisfying(BusinessException.class, failure -> {
                    assertThat(failure.getCode()).isEqualTo("8681");
                    assertThat(failure.getArgs()).contains("DO-001 HH-001 remaining 5 requested 10");
                });
    }

    @Test
    void successfulUsageCommandAcceptsTheNormalEnvelopeWithoutData() {
        server.expect(requestTo("http://sales.test/ref-usage/inventory/record"))
                .andRespond(withSuccess("{\"code\":\"0\"}", MediaType.APPLICATION_JSON));
        client.recordDoGiUsages(context, List.of(new RefUsageSoDTO()));
        server.verify();
    }
}
