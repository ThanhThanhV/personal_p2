package com.xdp.inv.mcp.tool;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.constant.InvToolConstants;
import com.xdp.inv.mcp.dto.InvChatDocument.Detail;
import com.xdp.inv.mcp.dto.InvChatDocument.Summary;
import com.xdp.inv.mcp.dto.InvChatDocument.WorkScope;
import com.xdp.inv.mcp.dto.InvChatPage;
import com.xdp.inv.mcp.dto.InvToolResult;
import com.xdp.inv.mcp.service.InvDocumentQueryService;
import com.xdp.inv.mcp.support.InvToolExecutor;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Set;

/**
 * Cổng MCP tìm và đọc chứng từ. Phân quyền danh sách và toàn bộ chi tiết được kiểm tại query service.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvDocumentTools {
    private final InvToolExecutor executor;
    private final InvDocumentQueryService documents;

    /**
     * Kiểm danh tính qua executor rồi gọi đúng use case; chi tiết 3W và tham số nằm trong constants.
     *
     * @see InvToolConstants.Descriptions#SEARCH_DOCUMENTS
     */
    @McpTool(name = InvToolConstants.Names.SEARCH_DOCUMENTS,
            description = InvToolConstants.Descriptions.SEARCH_DOCUMENTS,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false),
            metaProvider = InvRequiredUserContextMeta.class)
    public InvToolResult<InvChatPage<Summary>> search(
            @McpToolParam(description = InvToolConstants.Parameters.SITE_CODES) Set<String> siteCodes,
            @McpToolParam(required = false,
                    description = InvToolConstants.Parameters.WAREHOUSE_CODES) Set<String> warehouseCodes,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.DOCUMENT_KEYWORD) String keyword,
            @McpToolParam(required = false,
                    description = InvToolConstants.Parameters.TRANSACTION) String transaction,
            @McpToolParam(required = false,
                    description = InvToolConstants.Parameters.STATUSES)
            Set<Integer> statuses,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.DOCUMENT_FROM) String from,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.DOCUMENT_TO) String to,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.ONLY_CREATED_BY_ME)
            Boolean onlyCreatedByMe,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.WORK_SCOPE) WorkScope workScope,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.PAGE) Integer page,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.SIZE) Integer size) {
        return executor.execute(
                context -> documents.search(context, siteCodes, warehouseCodes, keyword, transaction, statuses,
                        from, to, Boolean.TRUE.equals(onlyCreatedByMe), workScope, page, size));
    }

    /**
     * Kiểm danh tính qua executor rồi gọi đúng use case; chi tiết 3W và tham số nằm trong constants.
     *
     * @see InvToolConstants.Descriptions#GET_DOCUMENT_DETAIL
     */
    @McpTool(name = InvToolConstants.Names.GET_DOCUMENT_DETAIL,
            description = InvToolConstants.Descriptions.GET_DOCUMENT_DETAIL,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false),
            metaProvider = InvRequiredUserContextMeta.class)
    public InvToolResult<Detail> detail(
            @McpToolParam(description = InvToolConstants.Parameters.SITE_CODES) Set<String> siteCodes,
            @McpToolParam(description = InvToolConstants.Parameters.DOCUMENT_CODE) String documentCode,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.PAGE) Integer page,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.SIZE) Integer size) {
        return executor.execute(context -> documents.detail(context, siteCodes, documentCode, page, size));
    }
}
