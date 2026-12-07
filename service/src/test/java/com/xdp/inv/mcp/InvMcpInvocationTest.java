package com.xdp.inv.mcp;

import com.xdp.inv.mcp.dto.InvChatPage;
import com.xdp.inv.mcp.dto.InvChatStock;
import com.xdp.inv.mcp.dto.InvChatDocument.WorkScope;
import com.xdp.inv.mcp.service.InvDocumentQueryService;
import com.xdp.inv.mcp.tool.InvDocumentTools;
import com.xdp.inv.mcp.service.InvStockQueryService;
import com.xdp.inv.mcp.support.InvToolExecutor;
import com.xdp.inv.mcp.tool.InvStockTools;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.tenant.TenantManager;
import com.xdp.mcpcenter.starter.context.McpUserContext;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.mcp.annotation.spring.SyncMcpAnnotationProviders;
import org.springframework.context.support.ResourceBundleMessageSource;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Gọi qua callback thật: kiểm binding JSON → tool → executor → context, không HTTP/DB.
 */
class InvMcpInvocationTest {
    private final InvStockQueryService stock = mock(InvStockQueryService.class);

    @Test
    void documentCallbackAllowsOmittedOptionalArgumentsAndKeepsApprovalScope() throws Exception {
        InvDocumentQueryService documents = mock(InvDocumentQueryService.class);
        TenantManager tenants = mock(TenantManager.class);
        when(tenants.getCurrentTenant()).thenReturn(new ThreadLocal<>());
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("language/message");
        InvDocumentTools tools = new InvDocumentTools(new InvToolExecutor(tenants, messages, "test-app"), documents);
        SyncToolSpecification spec = SyncMcpAnnotationProviders.toolSpecifications(List.of(tools)).stream()
                .filter(row -> row.tool().name().equals("inv_search_documents")).findFirst().orElseThrow();
        assertThat(spec.tool().inputSchema().get("required")).isEqualTo(List.of("siteCodes"));
        when(documents.search(any(), any(), any(), any(), any(), any(), any(), any(), any(Boolean.class),
                any(), any(), any())).thenAnswer(call -> {
            assertThat(call.<RequestContext>getArgument(0).getCompanyId()).isEqualTo(137L);
            assertThat(call.<Set<Integer>>getArgument(5)).containsExactly(2);
            assertThat(call.<WorkScope>getArgument(9)).isEqualTo(WorkScope.VISIBLE);
            assertThat(call.getArgument(2, Object.class)).isNull();
            return InvChatPage.of(List.of(), 0, 20, 0);
        });
        McpUserContext user = new McpUserContext("verified", List.of(), Map.of("cid", 137),
                Instant.now(), Instant.now().plusSeconds(60));
        CallToolResult result = McpUserContext.callWhere(user, () -> spec.callHandler().apply(
                mock(McpSyncServerExchange.class), new CallToolRequest("inv_search_documents", Map.of(
                        "siteCodes", List.of("HN"), "statuses", List.of(2), "workScope", "VISIBLE",
                        "from", "2026-11-01T00:00:00+07:00", "to", "2026-12-01T00:00:00+07:00"))));
        assertThat(new ObjectMapper().writeValueAsString(result)).contains("SUCCESS");
    }

    @AfterEach
    void clear() {
        RequestContext.clear();
    }

    @Test
    void callbackBindsArgumentsAndIgnoresUserAndCompanySpoofedInJson() throws Exception {
        SyncToolSpecification specification = specification();
        when(stock.search(any(), any(), any(), any(), any(), any(), any(), any())).thenAnswer(call -> {
            RequestContext context = call.getArgument(0);
            assertThat(context.getCompanyId()).isEqualTo(137L);
            assertThat(context.getRequester()).isEqualTo("verified");
            assertThat(call.<Set<String>>getArgument(1)).containsExactly("HN");
            assertThat(call.<Set<String>>getArgument(3)).containsExactly("A");
            return new InvChatStock(context.getRequestTime(), null, context.getRequestTime(), Set.of("HN"),
                    Set.of(), Set.of("A"), InvChatPage.of(List.of(), 0, 20, 0));
        });
        McpUserContext user = new McpUserContext("verified", List.of(), Map.of("cid", 137),
                Instant.now(), Instant.now().plusSeconds(60));
        CallToolResult result = McpUserContext.callWhere(user, () -> specification.callHandler()
                .apply(mock(McpSyncServerExchange.class), request()));
        assertThat(result.isError()).isFalse();
        assertThat(new ObjectMapper().writeValueAsString(result)).contains("SUCCESS", "allocationsAsOf");
        assertThat(RequestContext.current().getCompanyId()).isNull();
    }

    @Test
    void callbackWithoutAssertionReturnsForbiddenWithoutCallingBusinessService() {
        CallToolResult result = specification().callHandler().apply(mock(McpSyncServerExchange.class), request());
        assertThat(new ObjectMapper().writeValueAsString(result)).contains("FORBIDDEN");
        verifyNoInteractions(stock);
    }

    private SyncToolSpecification specification() {
        TenantManager tenants = mock(TenantManager.class);
        when(tenants.getCurrentTenant()).thenReturn(new ThreadLocal<>());
        ResourceBundleMessageSource messages = new ResourceBundleMessageSource();
        messages.setBasename("language/message");
        InvStockTools tools = new InvStockTools(new InvToolExecutor(tenants, messages, "configured-test-app"), stock);
        return SyncMcpAnnotationProviders.toolSpecifications(List.of(tools)).getFirst();
    }

    private CallToolRequest request() {
        return new CallToolRequest("inv_get_stock", Map.of("siteCodes", List.of("HN"), "itemCodes", List.of("A"),
                "companyId", 999, "uid", "forged-user"));
    }
}
