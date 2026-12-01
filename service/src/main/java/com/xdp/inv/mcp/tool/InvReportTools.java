package com.xdp.inv.mcp.tool;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.constant.InvToolConstants;
import com.xdp.inv.mcp.dto.InvChatReports.Alerts;
import com.xdp.inv.mcp.dto.InvChatReports.Movements;
import com.xdp.inv.mcp.dto.InvToolResult;
import com.xdp.inv.mcp.service.InvReportQueryService;
import com.xdp.inv.mcp.support.InvToolExecutor;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Cổng MCP cho lịch sử và cảnh báo; giữ nguyên ý nghĩa ngày và công thức của service báo cáo gốc.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvReportTools {
    private final InvToolExecutor executor;
    private final InvReportQueryService reports;

    /**
     * Kiểm danh tính qua executor rồi gọi đúng use case; chi tiết 3W và tham số nằm trong constants.
     *
     * @see InvToolConstants.Descriptions#GET_ITEM_MOVEMENTS
     */
    @McpTool(name = InvToolConstants.Names.GET_ITEM_MOVEMENTS,
            description = InvToolConstants.Descriptions.GET_ITEM_MOVEMENTS,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false),
            metaProvider = InvRequiredUserContextMeta.class)
    public InvToolResult<Movements> movements(
            @McpToolParam(description = InvToolConstants.Parameters.SITE_CODES) Set<String> siteCodes,
            @McpToolParam(description = InvToolConstants.Parameters.ITEM_CODES) Set<String> itemCodes,
            @McpToolParam(description = InvToolConstants.Parameters.MOVEMENT_FROM) String from,
            @McpToolParam(description = InvToolConstants.Parameters.MOVEMENT_TO) String to,
            @McpToolParam(required = false,
                    description = InvToolConstants.Parameters.WAREHOUSE_CODES) Set<String> warehouseCodes,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.PAGE) Integer page,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.SIZE) Integer size) {
        return executor.execute(context -> reports.movements(context, siteCodes, warehouseCodes, itemCodes,
                from, to, page, size));
    }

    /**
     * Kiểm danh tính qua executor rồi gọi đúng use case; chi tiết 3W và tham số nằm trong constants.
     *
     * @see InvToolConstants.Descriptions#GET_STOCK_ALERTS
     */
    @McpTool(name = InvToolConstants.Names.GET_STOCK_ALERTS,
            description = InvToolConstants.Descriptions.GET_STOCK_ALERTS,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false),
            metaProvider = InvRequiredUserContextMeta.class)
    public InvToolResult<Alerts> alerts(
            @McpToolParam(description = InvToolConstants.Parameters.SITE_CODES) Set<String> siteCodes,
            @McpToolParam(description = InvToolConstants.Parameters.END_OF_DAY) String endOfDay,
            @McpToolParam(required = false,
                    description = InvToolConstants.Parameters.WAREHOUSE_CODES) Set<String> warehouseCodes,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.PAGE) Integer page,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.SIZE) Integer size) {
        return executor.execute(context -> reports.alerts(context, siteCodes, warehouseCodes, endOfDay, page, size));
    }
}
