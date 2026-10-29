package com.xdp.inv.service.external;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.http.HttpMethod;
import java.util.Set;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static com.xdp.lib.utils.BaseState.ResponseCode.SUCCESS;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class PoItemUsageClientTest {
    private MockRestServiceServer server;
    private PoItemUsageClient client;
    private final RequestContext context = RequestContext.of(10L, "user");

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new PoItemUsageClient(builder.build());
        ReflectionTestUtils.setField(client, "serviceUrl", "http://po.test");
        ReflectionTestUtils.setField(client, "serviceKey", "test-key");
    }

    @Test
    void completeNegativeResponseAllowsChangeAndPropagatesContext() {
        server.expect(requestTo("http://po.test/item-usage/check?itemCode=ITEM-01"))
                .andExpect(header("cid", "10")).andExpect(header("uid", "user"))
                .andExpect(header("key", "test-key"))
                .andRespond(withSuccess("""
                        {"code":"%s","success":true,"data":{"PR":false,"PO":false,"GR":false,"PRICE_LIST":false,
                          "ITEM_PRICE_BANK":false,"REF_USAGE":false,"QUOTATION":false}}
                        """.formatted(SUCCESS.getCode()), MediaType.APPLICATION_JSON));
        assertThat(client.checkUsage(context, "ITEM-01"))
                .hasSize(7).containsEntry("REF_USAGE", false);
        server.verify();
    }

    @Test
    void batchPostsAllCodesOnceAndRequiresAllSixSourcesForEveryCode() {
        server.expect(requestTo("http://po.test/item-usage/check-batch"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("cid", "10"))
                .andExpect(header("uid", "user"))
                .andExpect(header("key", "test-key"))
                .andExpect(content().json("[\"ITEM-01\",\"ITEM-02\"]"))
                .andRespond(withSuccess("""
                        {"code":"%s","success":true,"data":{
                          "ITEM-01":{"PR":false,"PO":false,"GR":false,"PRICE_LIST":false,"ITEM_PRICE_BANK":false,"REF_USAGE":false,"QUOTATION":false},
                          "ITEM-02":{"PR":true,"PO":false,"GR":false,"PRICE_LIST":false,"ITEM_PRICE_BANK":false,"REF_USAGE":false,"QUOTATION":false}
                        }}
                        """.formatted(SUCCESS.getCode()), MediaType.APPLICATION_JSON));

        Map<String, Map<String, Boolean>> result = client.checkUsageBatch(context, Set.of("ITEM-01", "ITEM-02"));

        assertThat(result.get("ITEM-01")).hasSize(7).containsEntry("PR", false);
        assertThat(result.get("ITEM-02")).hasSize(7).containsEntry("PR", true);
        server.verify();
    }

    @Test
    void batchMissingOneItemFailsWithoutFallingBackToSingleItemRequests() {
        server.expect(requestTo("http://po.test/item-usage/check-batch"))
                .andRespond(withSuccess("""
                        {"code":"%s","success":true,"data":{"ITEM-01":{"PR":false,"PO":false,"GR":false,"PRICE_LIST":false,
                        "ITEM_PRICE_BANK":false,"REF_USAGE":false,"QUOTATION":false}}}
                        """.formatted(SUCCESS.getCode()), MediaType.APPLICATION_JSON));

        assertThatThrownBy(() -> client.checkUsageBatch(context, Set.of("ITEM-01", "ITEM-02")))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getCode()).isEqualTo(ValidationCode.item_unit_usage_check_failed.getCode()));
        server.verify();
    }

    @Test
    void batchMissingSourcesOrNullBooleanFails() {
        server.expect(anything()).andRespond(withSuccess(
                "{\"code\":\"%s\",\"success\":true,\"data\":{\"ITEM-01\":{\"PR\":null}}}"
                        .formatted(SUCCESS.getCode()), MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.checkUsageBatch(context, Set.of("ITEM-01")))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getCode()).isEqualTo(ValidationCode.item_unit_usage_check_failed.getCode()));
        server.verify();
    }

    @Test
    void emptyOrOversizedBatchNeverCallsPo() {
        assertThat(client.checkUsageBatch(context, Set.of())).isEmpty();
        Set<String> codes = IntStream.range(0, 1001).mapToObj(index -> "ITEM-" + index).collect(Collectors.toSet());
        assertThatThrownBy(() -> client.checkUsageBatch(context, codes)).isInstanceOf(BusinessException.class);
        server.verify();
    }

    @Test
    void incompleteResponseCannotBeTreatedAsNoUsage() {
        server.expect(anything()).andRespond(withSuccess("{\"code\":\"%s\",\"success\":true,\"data\":{\"PR\":false}}"
                        .formatted(SUCCESS.getCode()),
                MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.checkUsage(context, "ITEM-01"))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        assertThat(error.getCode()).isEqualTo(ValidationCode.item_unit_usage_check_failed.getCode()));
        server.verify();
    }

    @Test
    void serverFailureCannotBeTreatedAsNoUsage() {
        server.expect(anything()).andRespond(withServerError());
        assertThatThrownBy(() -> client.checkUsage(context, "ITEM-01"))
                .isInstanceOf(BusinessException.class);
        server.verify();
    }

    private String documentUsageJson(int status) {
        return """
                {"sources":{"PR":false,"PO":false,"GR":true,"PRICE_LIST":false,
                "ITEM_PRICE_BANK":false,"REF_USAGE":false,"QUOTATION":false},
                "documentCode":"GR-DR-20261015-000001","documentStatus":%s}
                """.formatted(status);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(ints = {1, 2, 5})
    void detailedBatchReturnsDocumentAndStatusWithTenantHeaders(int status) {
        server.expect(requestTo("http://po.test/item-usage/check-details-batch")).andExpect(method(HttpMethod.POST))
                .andExpect(header("cid", "10")).andExpect(header("uid", "user"))
                .andExpect(header("key", "test-key")).andExpect(content().json("[\"ITEM\"]"))
                .andRespond(withSuccess("{\"code\":\"" + SUCCESS.getCode() + "\",\"success\":true,\"data\":{\"ITEM\":"
                        + documentUsageJson(status) + "}}", MediaType.APPLICATION_JSON));
        var usage = client.checkUsageDetailsBatch(context, Set.of("ITEM")).get("ITEM");
        assertThat(usage.documentCode()).isEqualTo("GR-DR-20261015-000001");
        assertThat(usage.documentStatus()).isEqualTo(status);
        assertThat(usage.sources()).hasSize(7).containsEntry("GR", true);
        server.verify();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"missingItem", "missingSource", "nullFlag", "missingCode",
            "missingStatus", "blankCode", "invalidStatus", "missingDocument", "unexpectedDocument", "nullUsage", "oldApi"})
    void incompleteDetailedResponseCannotAllowDeactivation(String variant) {
        String usage = documentUsageJson(5);
        String data = switch (variant) {
            case "missingItem" -> "{}";
            case "missingSource" -> "{\"ITEM\":" + usage.replace("\"PR\":false,", "") + "}";
            case "nullFlag" -> "{\"ITEM\":" + usage.replace("\"PR\":false", "\"PR\":null") + "}";
            case "missingCode" -> "{\"ITEM\":" + usage.replace("\"GR-DR-20261015-000001\"", "null") + "}";
            case "missingStatus" -> "{\"ITEM\":" + usage.replace("\"documentStatus\":5", "\"documentStatus\":null") + "}";
            case "blankCode" -> "{\"ITEM\":" + usage.replace("GR-DR-20261015-000001", " ") + "}";
            case "invalidStatus" -> "{\"ITEM\":" + documentUsageJson(0) + "}";
            case "missingDocument" -> "{\"ITEM\":" + usage.replace("\"GR-DR-20261015-000001\"", "null")
                    .replace("\"documentStatus\":5", "\"documentStatus\":null") + "}";
            case "unexpectedDocument" -> "{\"ITEM\":" + usage.replace("\"GR\":true", "\"GR\":false") + "}";
            case "nullUsage" -> "{\"ITEM\":null}";
            default -> "{\"ITEM\":{\"PR\":false,\"PO\":false,\"GR\":false,\"PRICE_LIST\":false,"
                    + "\"ITEM_PRICE_BANK\":false,\"REF_USAGE\":false,\"QUOTATION\":false}}";
        };
        server.expect(requestTo("http://po.test/item-usage/check-details-batch"))
                .andRespond(withSuccess("{\"code\":\"" + SUCCESS.getCode() + "\",\"success\":true,\"data\":" + data + "}",
                        MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.checkUsageDetailsBatch(context, Set.of("ITEM")).get("ITEM")).isInstanceOf(BusinessException.class);
        server.verify();
    }

    @Test
    void detailedEndpointUnavailableDoesNotFallbackToOldEndpoint() {
        server.expect(requestTo("http://po.test/item-usage/check-details-batch")).andRespond(withResourceNotFound());
        assertThatThrownBy(() -> client.checkUsageDetailsBatch(context, Set.of("ITEM")).get("ITEM")).isInstanceOf(BusinessException.class);
        server.verify();
    }

    @Test
    void referenceOnlyUsageDoesNotInventDocumentStatus() {
        String usage = documentUsageJson(5).replace("\"GR\":true", "\"GR\":false")
                .replace("\"PRICE_LIST\":false", "\"PRICE_LIST\":true")
                .replace("\"GR-DR-20261015-000001\"", "null")
                .replace("\"documentStatus\":5", "\"documentStatus\":null");
        server.expect(requestTo("http://po.test/item-usage/check-details-batch"))
                .andRespond(withSuccess("{\"code\":\"" + SUCCESS.getCode() + "\",\"success\":true,\"data\":{\"ITEM\":" + usage + "}}",
                        MediaType.APPLICATION_JSON));
        var result = client.checkUsageDetailsBatch(context, Set.of("ITEM")).get("ITEM");
        assertThat(result.sources()).containsEntry("PRICE_LIST", true);
        assertThat(result.documentCode()).isNull();
        assertThat(result.documentStatus()).isNull();
        server.verify();
    }

}
