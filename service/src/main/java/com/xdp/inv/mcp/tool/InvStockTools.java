package com.xdp.inv.mcp.tool;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.constant.InvToolConstants;
import com.xdp.inv.mcp.dto.InvChatStock;
import com.xdp.inv.mcp.dto.InvToolResult;
import com.xdp.inv.mcp.service.InvStockQueryService;
import com.xdp.inv.mcp.support.InvToolExecutor;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Cổng MCP tra tồn chính thức. Tham số và mô tả 3W được quản lý trong InvToolConstants.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvStockTools {
    private final InvToolExecutor executor;
    private final InvStockQueryService stock;

    /**
     * Kiểm danh tính qua executor rồi gọi đúng use case; chi tiết 3W và tham số nằm trong constants.
     *
     * @see InvToolConstants.Descriptions#GET_STOCK
     */
    @McpTool(name = InvToolConstants.Names.GET_STOCK, description = InvToolConstants.Descriptions.GET_STOCK,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false),
            metaProvider = InvRequiredUserContextMeta.class)
    public InvToolResult<InvChatStock> stock(
            @McpToolParam(description = InvToolConstants.Parameters.SITE_CODES) Set<String> siteCodes,
            @McpToolParam(description = InvToolConstants.Parameters.ITEM_CODES) Set<String> itemCodes,
            @McpToolParam(required = false,
                    description = InvToolConstants.Parameters.WAREHOUSE_CODES) Set<String> warehouseCodes,
            @McpToolParam(required = false,
                    description = InvToolConstants.Parameters.LOCATION_CODES) Set<String> locationCodes,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.STOCK_BEFORE)
            String stockBefore,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.PAGE) Integer page,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.SIZE) Integer size) {
        return executor.execute(context -> stock.search(context, siteCodes, warehouseCodes, itemCodes,
                locationCodes, stockBefore, page, size));
    }
}
