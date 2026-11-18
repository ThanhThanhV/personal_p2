package com.xdp.scm_inv.sdk.client;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class MdCatalogClientTest {
    @Test
    void loadsCurrentMinMaxAndConversionsByBatchFromMd() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        MdCatalogClient client = new MdCatalogClient(builder.build(), "https://md.test", "test-key");
        server.expect(requestTo("https://md.test/v2/item/lookup"))
                .andExpect(header("cid", "137")).andExpect(header("uid", "tester"))
                .andExpect(header("key", "test-key")).andExpect(content().json("{\"codes\":[\"A\"]}"))
                .andRespond(withSuccess("""
                        {"code":"0","data":[{"id":1,"code":"A","unit":"EA","minOnHand":10,"maxOnHand":100}]}
                        """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://md.test/v2/item/exchanges/lookup"))
                .andExpect(content().json("{\"itemIds\":[1]}"))
                .andRespond(withSuccess("""
                        {"code":"0","data":[{"id":2,"itemId":1,"fromUnit":"BOX","toUnit":"EA","rate":10}]}
                        """, MediaType.APPLICATION_JSON));
        assertThat(client.items(RequestContext.of(137L, "tester"), Set.of("A")))
                .hasEntrySatisfying("A", item -> {
                    assertThat(item.getMinOnHand()).isEqualTo(10);
                    assertThat(item.getMaxOnHand()).isEqualTo(100);
                    assertThat(item.getExchanges()).hasSize(1);
                });
        server.verify();
    }

    @Test
    void upstreamBusinessFailureCannotBecomeEmptyCatalog() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        MdCatalogClient client = new MdCatalogClient(builder.build(), "https://md.test", "test-key");
        server.expect(requestTo("https://md.test/v2/item/lookup"))
                .andRespond(withSuccess("{\"code\":\"4003\",\"message\":\"MD unavailable\"}", MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> client.items(RequestContext.of(137L, "tester"), Set.of("A")))
                .isInstanceOf(BusinessException.class).hasMessageContaining("unavailable");
        server.verify();
    }
}
