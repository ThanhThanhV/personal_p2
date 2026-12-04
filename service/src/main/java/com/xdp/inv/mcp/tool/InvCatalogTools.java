package com.xdp.inv.mcp.tool;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.constant.InvToolConstants;
import com.xdp.inv.mcp.dto.InvChatCatalog.Context;
import com.xdp.inv.mcp.dto.InvChatCatalog.ItemMatches;
import com.xdp.inv.mcp.dto.InvChatCatalog.Storage;
import com.xdp.inv.mcp.dto.InvChatCatalog.StorageMatches;
import com.xdp.inv.mcp.dto.InvChatCatalog.Location;
import com.xdp.inv.mcp.dto.InvChatPage;
import com.xdp.inv.mcp.dto.InvToolResult;
import com.xdp.inv.mcp.service.InvCatalogQueryService;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.inv.mcp.support.InvToolExecutor;
import com.xdp.inv.mcp.utils.InvToolInputUtils;
import com.xdp.md.sdk.dto.SiteDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Set;

/**
 * Công bố tool xác định ngữ cảnh, hàng và kho. Mọi lời gọi đi qua executor xác thực trước khi đọc danh mục.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvCatalogTools {
    private final InvToolExecutor executor;
    private final InvQueryScope scopes;
    private final InvCatalogQueryService catalog;

    /**
     * Tra danh mục vị trí trong site/kho đã kiểm quyền trước khi dùng locationCodes.
     */
    @McpTool(name = InvToolConstants.Names.FIND_LOCATIONS, description = InvToolConstants.Descriptions.FIND_LOCATIONS,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false),
            metaProvider = InvRequiredUserContextMeta.class)
    public InvToolResult<InvChatPage<Location>> findLocations(
            @McpToolParam(description = InvToolConstants.Parameters.SITE_CODES) Set<String> siteCodes,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.WAREHOUSE_CODES)
            Set<String> warehouseCodes,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.STORAGE_KEYWORD) String keyword,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.PAGE) Integer page,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.SIZE) Integer size) {
        return executor.execute(
                context -> catalog.findLocations(context, siteCodes, warehouseCodes, keyword, page, size));
    }

    /**
     * Kiểm danh tính qua executor rồi gọi đúng use case; chi tiết 3W và tham số nằm trong constants.
     *
     * @see InvToolConstants.Descriptions#GET_QUERY_CONTEXT
     */
    @McpTool(name = InvToolConstants.Names.GET_QUERY_CONTEXT,
            description = InvToolConstants.Descriptions.GET_QUERY_CONTEXT,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false),
            metaProvider = InvRequiredUserContextMeta.class)
    public InvToolResult<Context> context(
            @McpToolParam(required = false, description = InvToolConstants.Parameters.PAGE) Integer page,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.SIZE) Integer size) {
        return executor.execute(context -> {
            PageRequest paging = InvToolInputUtils.page(page, size);
            List<SiteDTO> sites = scopes.readableSites(context);
            List<Storage> content = sites.stream().skip(paging.getOffset()).limit(paging.getPageSize())
                    .map(site -> new Storage(site.getCode(), site.getName(), site.getCode(), null)).toList();
            return new Context(context.getCompanyId(), context.getRequester(), context.getTimezone().getId(),
                    context.getRequestTime(), InvChatPage.of(content, paging.getPageNumber(),
                    paging.getPageSize(), sites.size()), InvMcpConstants.SITE_AGGREGATE_POLICY);
        });
    }

    /**
     * Kiểm danh tính qua executor rồi gọi đúng use case; chi tiết 3W và tham số nằm trong constants.
     *
     * @see InvToolConstants.Descriptions#FIND_ITEMS
     */
    @McpTool(name = InvToolConstants.Names.FIND_ITEMS, description = InvToolConstants.Descriptions.FIND_ITEMS,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false),
            metaProvider = InvRequiredUserContextMeta.class)
    public InvToolResult<ItemMatches> findItems(
            @McpToolParam(description = InvToolConstants.Parameters.ITEM_KEYWORD) String keyword,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.LIMIT) Integer limit) {
        return executor.execute(context -> catalog.findItems(context, keyword, limit));
    }

    /**
     * Kiểm danh tính qua executor rồi gọi đúng use case; chi tiết 3W và tham số nằm trong constants.
     *
     * @see InvToolConstants.Descriptions#FIND_STORAGE
     */
    @McpTool(name = InvToolConstants.Names.FIND_STORAGE, description = InvToolConstants.Descriptions.FIND_STORAGE,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false),
            metaProvider = InvRequiredUserContextMeta.class)
    public InvToolResult<StorageMatches> findStorage(
            @McpToolParam(description = InvToolConstants.Parameters.SITE_CODES) Set<String> siteCodes,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.STORAGE_KEYWORD) String keyword,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.PAGE) Integer page,
            @McpToolParam(required = false, description = InvToolConstants.Parameters.SIZE) Integer size) {
        return executor.execute(context -> catalog.findWarehouses(context, siteCodes, keyword, page, size));
    }
}
