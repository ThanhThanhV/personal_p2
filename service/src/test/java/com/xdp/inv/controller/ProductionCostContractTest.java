package com.xdp.inv.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.service.ProductionCostService;
import com.xdp.inv.service.ProductionCostServiceTest;
import com.xdp.inv.utils.ApplicationPermission;
import com.xdp.lib.annotation.ActionMapping;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.exceptions.GlobalExceptionHandler;
import com.xdp.lib.utils.StaticContextAccessor;
import com.xdp.scm_inv.sdk.api.SharedInvHeaderAPI;
import com.xdp.scm_inv.sdk.dto.ProductionCostUpdateResult;
import com.xdp.scm_inv.sdk.dto.request.ProductionCostUpdateRequest;
import com.xdp.scm_inv.sdk.utils.ProductionCostValidation;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestClient;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.MessageFormat;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ProductionCostContractTest {

    @Test
    void sdkSendsOneBatchWithContextAndDecodesTypedResults() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        SharedInvHeaderAPI api = api(builder);
        server.expect(requestTo("http://inventory.test/inv-header/production-costs"))
                .andExpect(method(HttpMethod.POST)).andExpect(header("cid", "137"))
                .andExpect(header("uid", "costing")).andExpect(header("key", "fixture-key"))
                .andExpect(content().json("""
                        [{"invHeaderCode":"GR-TEST","transactions":[{"unitCost":1997,"refId":99,
                          "refType":"MRP-INV-REQ","prdOrdId":88,"prdOrdCode":"PRO-88"}]}]
                        """))
                .andRespond(withSuccess("""
                        {"data":[{"invHeaderCode":"GR-TEST","updatedTransactions":1,
                          "unchangedTransactions":0,"updatedAccountingRows":2,"totalAmount":4992.500000}]}
                        """, MediaType.APPLICATION_JSON));

        List<ProductionCostUpdateResult> results = api.updateProductionCosts(RequestContext.of(137L, "costing"),
                List.of(ProductionCostServiceTest.request("1997")));

        assertThat(results).singleElement().satisfies(result -> {
            assertThat(result.getInvHeaderCode()).isEqualTo("GR-TEST");
            assertThat(result.getUpdatedTransactions()).isEqualTo(1);
            assertThat(result.getTotalAmount()).isEqualByComparingTo("4992.5");
            assertThat(result.getUpdatedAccountingRows()).isEqualTo(2);
        });
        server.verify();
    }

    @Test
    void sdkDoesNotSwallowHttpFailuresOrEmptyBusinessErrorEnvelopes() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        SharedInvHeaderAPI api = api(builder);
        server.expect(requestTo("http://inventory.test/inv-header/production-costs")).andRespond(withServerError());
        server.expect(requestTo("http://inventory.test/inv-header/production-costs"))
                .andRespond(withSuccess("{\"data\":null}", MediaType.APPLICATION_JSON));
        List<ProductionCostUpdateRequest> payload = List.of(ProductionCostServiceTest.request("1997"));

        assertThatThrownBy(() -> api.updateProductionCosts(RequestContext.of(137L, "costing"), payload))
                .isInstanceOf(RuntimeException.class);
        assertThatThrownBy(() -> api.updateProductionCosts(RequestContext.of(137L, "costing"), payload))
                .isInstanceOf(BusinessException.class);
        server.verify();
    }

    @Test
    void sdkAcceptsTheMinimalPayloadAndLeavesSourceTypeForInventoryToResolve() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        SharedInvHeaderAPI api = api(builder);
        server.expect(requestTo("http://inventory.test/inv-header/production-costs"))
                .andExpect(method(HttpMethod.POST)).andExpect(content().json("""
                        [{"invHeaderCode":"GR-TEST","transactions":[{"unitCost":1997,"refId":99}]}]
                        """))
                .andExpect(content().string(not(containsString("MRP-INV-REQ"))))
                .andRespond(withSuccess("""
                        {"data":[{"invHeaderCode":"GR-TEST","updatedTransactions":1,
                          "unchangedTransactions":0,"totalAmount":3994}]}
                        """, MediaType.APPLICATION_JSON));
        ProductionCostUpdateRequest request = new ObjectMapper().convertValue(
                Map.of("invHeaderCode", "GR-TEST", "transactions",
                        List.of(Map.of("unitCost", 1997, "refId", 99))), ProductionCostUpdateRequest.class);

        assertThat(api.updateProductionCosts(RequestContext.of(137L, "costing"), List.of(request)))
                .singleElement().satisfies(result -> {
                    assertThat(result.getUpdatedTransactions()).isEqualTo(1);
                    assertThat(result.getUpdatedAccountingRows()).isNull();
                });
        server.verify();
    }

    @Test
    void controllerAcceptsAnArrayAndReturnsTheStandardEnvelopeWithUpdatePermission() throws Exception {
        ProductionCostService service = mock(ProductionCostService.class);
        when(service.updateCosts(any(), anyList())).thenReturn(List.of(ProductionCostUpdateResult.builder()
                .invHeaderCode("GR-TEST").updatedTransactions(1).totalAmount(new BigDecimal("4992.5")).build()));
        MockMvc mvc = MockMvcBuilders.standaloneSetup(new ProductionCostController(service)).build();

        mvc.perform(post("/inv-header/production-costs").header("cid", "137").header("uid", "costing")
                        .contentType(MediaType.APPLICATION_JSON).content(new ObjectMapper().writeValueAsString(
                                List.of(ProductionCostServiceTest.request("1997")))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].invHeaderCode").value("GR-TEST"))
                .andExpect(jsonPath("$.data[0].totalAmount").value(4992.5));
        ActionMapping permission = ProductionCostController.class.getMethod("updateCosts", Long.class,
                String.class, List.class).getAnnotation(ActionMapping.class);
        assertThat(permission.action()).containsExactly(ApplicationPermission.UPDATE);
    }

    @Test
    void eachBusinessErrorHasResolvableMessagesInAllLocales() throws Exception {
        for (String resource : List.of("language/message.properties", "language/message_vi.properties",
                "language/message_lo.properties")) {
            Properties messages = new Properties();
            try (InputStream source = getClass().getClassLoader().getResourceAsStream(resource)) {
                assertThat(source).isNotNull();
                messages.load(new InputStreamReader(source, StandardCharsets.UTF_8));
            }
            assertThat(Arrays.stream(ProductionCostValidation.values()).map(ProductionCostValidation::getCode))
                    .doesNotHaveDuplicates();
            for (ProductionCostValidation validation : ProductionCostValidation.values()) {
                String message = messages.getProperty(validation.getMsg());
                assertThat(message).as(resource + ":" + validation.getMsg()).isNotBlank();
                assertThat(MessageFormat.format(message, "GR-TEST", "99", "1997", "2000", "BOX", "PRO-88"))
                        .doesNotContainPattern("\\{\\d+}");
            }
        }
    }

    @Test
    void controllerDoesNotExposeSqlFromDatabaseFailures() throws Exception {
        ProductionCostService service = mock(ProductionCostService.class);
        when(service.updateCosts(any(), anyList()))
                .thenThrow(new DataAccessResourceFailureException("SECRET_SQL_FIXTURE"));
        GlobalExceptionHandler handler = mock(GlobalExceptionHandler.class);
        when(handler.getPrefix()).thenReturn("SCM-INV");
        when(handler.getSeparate()).thenReturn("-");
        try (MockedStatic<StaticContextAccessor> beans = mockStatic(StaticContextAccessor.class)) {
            beans.when(() -> StaticContextAccessor.getBean(GlobalExceptionHandler.class)).thenReturn(handler);
            MockMvc mvc = MockMvcBuilders.standaloneSetup(new ProductionCostController(service)).build();
            MvcResult result = mvc.perform(post("/inv-header/production-costs").header("cid", "137")
                    .contentType(MediaType.APPLICATION_JSON).content(new ObjectMapper().writeValueAsString(
                            List.of(ProductionCostServiceTest.request("1997")))))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.success").value(false)).andReturn();

            assertThat(result.getResponse().getContentAsString()).doesNotContain("SECRET_SQL_FIXTURE");
        }
    }

    private SharedInvHeaderAPI api(RestClient.Builder builder) {
        SharedInvHeaderAPI api = new SharedInvHeaderAPI(builder.build());
        ReflectionTestUtils.setField(api, "scmInvServiceURL", "http://inventory.test");
        ReflectionTestUtils.setField(api, "scmInvServiceKey", "fixture-key");
        return api;
    }
}
