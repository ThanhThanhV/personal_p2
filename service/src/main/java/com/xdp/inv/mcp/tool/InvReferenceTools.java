package com.xdp.inv.mcp.tool;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.constant.InvToolConstants;
import com.xdp.inv.mcp.dto.InvChatReference;
import com.xdp.inv.mcp.dto.InvToolResult;
import com.xdp.inv.mcp.service.InvReferenceQueryService;
import com.xdp.inv.mcp.support.InvToolExecutor;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Transport truy vết GR → Kho; không đưa SDK PO hoặc thao tác ghi vào luồng chat.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvReferenceTools {
    private final InvToolExecutor executor;
    private final InvReferenceQueryService references;

    @McpTool(name = InvToolConstants.Names.SEARCH_GR_RECEIPTS,
            description = InvToolConstants.Descriptions.SEARCH_GR_RECEIPTS,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false),
            metaProvider = InvRequiredUserContextMeta.class)
    public InvToolResult<InvChatReference> receipts(
            @McpToolParam(description = InvToolConstants.Parameters.SITE_CODES) Set<String> siteCodes,
            @McpToolParam(description = InvToolConstants.Parameters.GR_CODE) String grCode,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.WAREHOUSE_CODES)
            Set<String> warehouseCodes,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.PAGE) Integer page,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.SIZE) Integer size) {
        return executor.execute(context -> references.receipts(context, siteCodes, warehouseCodes, grCode, page, size));
    }
}
