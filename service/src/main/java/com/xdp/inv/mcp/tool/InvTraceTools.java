package com.xdp.inv.mcp.tool;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.constant.InvToolConstants;
import com.xdp.inv.mcp.dto.InvChatTrace.Lots;
import com.xdp.inv.mcp.dto.InvChatTrace.Serials;
import com.xdp.inv.mcp.dto.InvToolResult;
import com.xdp.inv.mcp.service.InvTraceQueryService;
import com.xdp.inv.mcp.support.InvToolExecutor;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Cổng MCP tra lô/HSD và serial hiện tại; không biến số dư lô hoặc số serial thành khả dụng Kho.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvTraceTools {
    private final InvToolExecutor executor;
    private final InvTraceQueryService trace;

    /**
     * Kiểm danh tính qua executor rồi gọi đúng use case; chi tiết 3W và tham số nằm trong constants.
     *
     * @see InvToolConstants.Descriptions#FIND_LOTS
     */
    @McpTool(name = InvToolConstants.Names.FIND_LOTS, description = InvToolConstants.Descriptions.FIND_LOTS,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false),
            metaProvider = InvRequiredUserContextMeta.class)
    public InvToolResult<Lots> lots(
            @McpToolParam(description = InvToolConstants.Parameters.SITE_CODES) Set<String> siteCodes,
            @McpToolParam(description = InvToolConstants.Parameters.ITEM_CODES) Set<String> itemCodes,
            @McpToolParam(required = false,
                    description = InvToolConstants.Parameters.WAREHOUSE_CODES) Set<String> warehouseCodes,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.EXPIRED_AFTER)
            String expiredAfter,
            @McpToolParam(required = false,
                    description = InvToolConstants.Parameters.EXPIRED_ON_OR_BEFORE) String expiredOnOrBefore,
            @McpToolParam(required = false,
                    description = InvToolConstants.Parameters.REMAINING_ONLY) Boolean remainingOnly,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.PAGE) Integer page,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.SIZE) Integer size) {
        return executor.execute(context -> trace.lots(context, siteCodes, warehouseCodes, itemCodes,
                expiredAfter, expiredOnOrBefore, !Boolean.FALSE.equals(remainingOnly), page, size));
    }

    /**
     * Kiểm danh tính qua executor rồi gọi đúng use case; chi tiết 3W và tham số nằm trong constants.
     *
     * @see InvToolConstants.Descriptions#FIND_SERIALS
     */
    @McpTool(name = InvToolConstants.Names.FIND_SERIALS, description = InvToolConstants.Descriptions.FIND_SERIALS,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false),
            metaProvider = InvRequiredUserContextMeta.class)
    public InvToolResult<Serials> serials(
            @McpToolParam(description = InvToolConstants.Parameters.SITE_CODES) Set<String> siteCodes,
            @McpToolParam(description = InvToolConstants.Parameters.SERIAL_KEYWORD) String keyword,
            @McpToolParam(required = false,
                    description = InvToolConstants.Parameters.WAREHOUSE_CODES) Set<String> warehouseCodes,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.PAGE) Integer page,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.SIZE) Integer size) {
        return executor.execute(context -> trace.serials(context, siteCodes, warehouseCodes, keyword, page, size));
    }
}
