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
}
