package com.xdp.inv.mcp.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.dto.InvChatCatalog.Item;
import com.xdp.inv.mcp.dto.InvChatCatalog.ItemMatches;
import com.xdp.inv.mcp.dto.InvChatCatalog.MatchMode;
import com.xdp.inv.mcp.dto.InvChatCatalog.Storage;
import com.xdp.inv.mcp.dto.InvChatCatalog.StorageMatches;
import com.xdp.inv.mcp.dto.InvChatCatalog.Location;
import com.xdp.inv.mcp.dto.InvChatPage;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.inv.mcp.support.InvQueryScope.Scope;
import com.xdp.inv.mcp.support.InvToolProblem;
import com.xdp.inv.mcp.utils.InvSearchUtils;
import com.xdp.inv.mcp.utils.InvToolInputUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.record.ItemRecords.PageRecord;
import com.xdp.md.sdk.dto.record.StorageRecords;
import com.xdp.md.sdk.dto.request.ItemRequests.SearchRequest;
import com.xdp.md.sdk.dto.request.StorageRequests;
import com.xdp.md.sdk.shared.ItemSharedService;
import com.xdp.md.sdk.shared.WarehouseSharedService;
import com.xdp.md.sdk.shared.WarehouseLocationSharedService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Điều phối danh mục MD cho chat: mã chính xác trước, gợi ý có giới hạn sau.
 * Không đọc toàn bộ danh mục hoặc yêu cầu hàng phải có số tồn dương.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvCatalogQueryService {
    private final MdInventoryCatalog catalog;
    private final InvQueryScope scopes;
    private final ItemSharedService items;
    private final WarehouseSharedService warehouses;
    private final WarehouseLocationSharedService locations;

    /**
     * Truy vấn MD có phân trang sau kiểm scope; không tải mọi vị trí về JVM hoặc lọc bỏ dòng sai quyền.
     */
    public InvChatPage<Location> findLocations(RequestContext context, Set<String> siteCodes,
                                               Set<String> warehouseCodes, String keyword, Integer page, Integer size) {
        Scope scope = scopes.resolve(context, siteCodes, warehouseCodes);
        PageRequest paging = InvToolInputUtils.page(page, size);
        String query = InvToolInputUtils.text(keyword, false);
        StorageRequests.SearchRequest input = new StorageRequests.SearchRequest(query, Constants.ENTITY_ACTIVE,
                null, null, scope.siteIds(), null, scope.warehouseIds().isEmpty() ? null : scope.warehouseIds(),
                null, null, null, null, true, paging.getPageNumber(), paging.getPageSize());
        StorageRecords.PageRecord<WarehouseLocationDTO> result =
                locations.search(context.getCompanyId(), context.getRequester(), input);
        if (result.content().stream().anyMatch(row -> !scopes.active(context, row.getCompanyId(), row.getStatus())
                || !scope.siteIds().contains(row.getSiteId())
                || !scope.warehouseIds().isEmpty() && !scope.warehouseIds().contains(row.getWarehouseId()))) {
            throw InvToolProblem.denied();
        }
        return InvChatPage.of(result.content().stream().map(row -> new Location(row.getCode(), row.getName(),
                        row.getSiteCode(), row.getWarehouseCode(), row.getType())).toList(), paging.getPageNumber(),
                paging.getPageSize(), result.totalElements());
    }

    /**
     * Tìm mã chính xác không phân biệt hoa/thường; kết quả keyword/gần đúng luôn yêu cầu khách xác nhận.
     */
    public ItemMatches findItems(
            RequestContext context,
            String keyword,
            Integer limit
    ) {
        String query = InvToolInputUtils.code(keyword);
        int size = InvToolInputUtils.page(0, limit).getPageSize();
        List<ItemDTO> exact = catalog.itemsByCodes(context, Set.of(query), true).values().stream()
                .filter(item -> scopes.active(context, item.getCompanyId(), item.getStatus()))
                .sorted(Comparator.comparing(ItemDTO::getCode)).toList();
        if (!exact.isEmpty()) {
            List<Item> candidates = exact.stream().limit(size).map(this::item).toList();
            return new ItemMatches(query, query, MatchMode.EXACT_CODE, exact.size() != 1, false,
                    InvChatPage.of(candidates, 0, size, exact.size()), List.of());
        }
        String providerQuery = InvToolInputUtils.text(query, true);
        PageRecord response = search(context, providerQuery);
        MatchMode mode = MatchMode.KEYWORD;
        String normalized = InvToolInputUtils.searchKey(query);
        if (response.content().isEmpty() && !normalized.equals(providerQuery)) {
            providerQuery = normalized;
            response = search(context, providerQuery);
            mode = MatchMode.NORMALIZED_KEYWORD;
        }
        String anchor = InvSearchUtils.anchor(query);
        if (response.content().isEmpty() && anchor.length() >= InvMcpConstants.Limits.MIN_ANCHOR_LENGTH &&
                !anchor.equals(providerQuery)) {
            providerQuery = anchor;
            response = search(context, providerQuery);
            mode = MatchMode.SUGGESTION;
        }
        List<Item> ranked = response.content().stream()
                .filter(item -> scopes.active(context, item.getCompanyId(), item.getStatus()))
                .sorted(Comparator.comparingInt((ItemDTO item) ->
                                InvSearchUtils.score(query, item.getCode(), item.getName()))
                        .thenComparing(ItemDTO::getCode))
                .limit(size).map(this::item).toList();
        // Số dòng chỉ thuộc pool đã xem, không phải số kết quả fuzzy trên toàn bộ danh mục.
        return new ItemMatches(query, providerQuery, ranked.isEmpty() ? MatchMode.NO_CANDIDATE : mode, true,
                response.total() > ranked.size(), InvChatPage.of(ranked, 0, size, ranked.size()),
                List.of(ranked.isEmpty() ? InvMcpConstants.Messages.TRY_ANOTHER_KEYWORD :
                        InvMcpConstants.Messages.CONFIRM_CANDIDATE));
    }

    /**
     * Tìm kho trong các site đã được cấp quyền. Khi nới từ khóa để gợi ý, giữ scope và đánh dấu SUGGESTION.
     */
    public StorageMatches findWarehouses(
            RequestContext context,
            Set<String> siteCodes,
            String keyword,
            Integer page,
            Integer size
    ) {
        Scope scope = scopes.resolve(context, siteCodes, Set.of());
        PageRequest paging = InvToolInputUtils.page(page, size);
        String query = InvToolInputUtils.text(keyword, false);
        String providerQuery = query;
        StorageRecords.PageRecord<WarehouseDTO> response = warehouseSearch(context, scope, providerQuery, paging);
        MatchMode mode = query == null ? MatchMode.BROWSE : MatchMode.KEYWORD;
        if (query != null && response.content().isEmpty() && paging.getPageNumber() == 0) {
            String normalized = InvToolInputUtils.searchKey(query);
            if (!normalized.equals(query)) {
                providerQuery = normalized;
                response = warehouseSearch(context, scope, providerQuery, paging);
                mode = MatchMode.NORMALIZED_KEYWORD;
            }
            if (response.content().isEmpty()) {
                // Chỉ gợi ý từ một trang có giới hạn TRONG site đã kiểm quyền, không đổi scope.
                providerQuery = null;
                response = warehouseSearch(context, scope, null,
                        PageRequest.of(0, InvMcpConstants.Limits.CANDIDATE_LIMIT));
                mode = MatchMode.SUGGESTION;
            }
        }
        if (response.content().stream().anyMatch(row -> !scope.siteIds().contains(row.getSiteId())
                || !scopes.active(context, row.getCompanyId(), row.getStatus()))) {
            throw InvToolProblem.denied();
        }
        boolean suggestion = mode == MatchMode.SUGGESTION;
        List<WarehouseDTO> candidates = suggestion ? response.content().stream()
                .sorted(Comparator.comparingInt((WarehouseDTO row) ->
                                InvSearchUtils.score(query, row.getCode(), row.getName()))
                        .thenComparing(WarehouseDTO::getCode)).limit(paging.getPageSize()).toList() :
                response.content();
        List<Storage> rows = candidates.stream()
                .map(row -> new Storage(row.getCode(), row.getName(), row.getSiteCode(), row.getCode())).toList();
        return new StorageMatches(query, providerQuery, mode, true,
                suggestion && response.totalElements() > rows.size(),
                InvChatPage.of(rows, paging.getPageNumber(), paging.getPageSize(),
                        suggestion ? rows.size() : response.totalElements()));
    }

    private StorageRecords.PageRecord<WarehouseDTO> warehouseSearch(RequestContext context, Scope scope,
                                                                    String keyword, PageRequest paging) {
        StorageRequests.SearchRequest input =
                new StorageRequests.SearchRequest(keyword, Constants.ENTITY_ACTIVE, null, null,
                        scope.siteIds(), null, null, null, null, null, null, true,
                        paging.getPageNumber(), paging.getPageSize());
        return warehouses.search(context.getCompanyId(), context.getRequester(), input);
    }

    private PageRecord search(RequestContext context, String keyword) {
        return items.searchV2(context.getCompanyId(), context.getRequester(),
                new SearchRequest(keyword, Constants.ENTITY_ACTIVE, null, null, null, 0,
                        InvMcpConstants.Limits.CANDIDATE_LIMIT));
    }

    private Item item(ItemDTO source) {
        return new Item(source.getCode(), source.getName(), source.getUnit());
    }
}
