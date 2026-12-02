package com.xdp.inv.mcp.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.dto.InvChatPage;
import com.xdp.inv.mcp.dto.InvChatStock;
import com.xdp.inv.mcp.dto.InvChatStock.Row;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.inv.mcp.support.InvQueryScope.Scope;
import com.xdp.inv.mcp.support.InvToolProblem;
import com.xdp.inv.mcp.utils.InvToolInputUtils;
import com.xdp.inv.service.stock.ItemWarehouseAvailabilityService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.dto.request.ItemWarehouseAvailabilityRequest;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Resolve đầy đủ mã và scope đã cấp quyền trước khi gọi service availability hiện hữu.
 * DTO chat ghi riêng mốc tồn và mốc giữ để không diễn giải sai dữ liệu lịch sử.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvStockQueryService {
    private final InvQueryScope scopes;
    private final MdInventoryCatalog catalog;
    private final ItemWarehouseAvailabilityService stock;

    /**
     * Tra một trang tồn sau khi kiểm đủ mã hàng/site/kho/vị trí; không âm thầm bỏ mã resolve thiếu.
     */
    public InvChatStock search(
            RequestContext context,
            Set<String> siteCodes,
            Set<String> warehouseCodes,
            Set<String> itemCodes,
            Set<String> locationCodes,
            String before,
            Integer page,
            Integer size
    ) {
        PageRequest paging = InvToolInputUtils.page(page, size);
        Instant cutoff = InvToolInputUtils.instant(before);
        Scope scope = scopes.resolve(context, siteCodes, warehouseCodes);
        Map<String, ItemDTO> items = scopes.items(context, itemCodes);
        Set<String> requestedLocations = InvToolInputUtils.codes(locationCodes, false);
        Map<String, WarehouseLocationDTO> locations = catalog.physicalLocationsByCodes(context, requestedLocations);
        if (!locations.keySet().containsAll(requestedLocations)
                || locations.values().stream().anyMatch(location -> !belongsToScope(context, scope, location))) {
            throw InvToolProblem.denied();
        }
        ItemWarehouseAvailabilityRequest input = new ItemWarehouseAvailabilityRequest();
        input.setSiteIds(scope.siteIds());
        input.setWarehouseIds(scope.warehouseIds());
        input.setItemIds(items.values().stream().map(ItemDTO::getId).collect(Collectors.toSet()));
        input.setLocationIds(locations.values().stream().map(WarehouseLocationDTO::getId).collect(Collectors.toSet()));
        input.setToDate(cutoff);
        input.setPage(paging.getPageNumber());
        input.setSize(paging.getPageSize());
        ItemWarehouseAvailabilityResponse result = stock.search(context, input);
        return new InvChatStock(context.getRequestTime(), cutoff, context.getRequestTime(),
                scope.siteCodes(), scope.warehouseCodes(), Set.copyOf(items.keySet()),
                InvChatPage.of(result.getContent().stream().map(Row::from).toList(),
                        result.getPage(), result.getSize(), result.getTotalElements()));
    }

    /**
     * Vị trí phải active trong cùng tenant và thuộc cả site lẫn bộ lọc kho đã resolve.
     */
    private boolean belongsToScope(RequestContext context, Scope scope, WarehouseLocationDTO location) {
        boolean permittedWarehouse = scope.warehouseIds().isEmpty()
                || scope.warehouseIds().contains(location.getWarehouseId());

        return scopes.active(context, location.getCompanyId(), location.getStatus())
                && scope.siteIds().contains(location.getSiteId())
                && permittedWarehouse;
    }
}
