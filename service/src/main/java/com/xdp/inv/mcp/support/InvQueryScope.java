package com.xdp.inv.mcp.support;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.utils.InvToolInputUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.Constants;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Quyền site theo MD hiện hành. READ_ONLY theo người tạo không đủ để đọc tổng tồn của cả site.
 * Chặn trước query, không đọc toàn công ty rồi mới lọc trang trả về.
 */
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvQueryScope {
    private final MdInventoryCatalog catalog;

    /**
     * Lấy site active cùng công ty có quyền đọc tổng hợp bằng rule site admin/member READ_GROUP của MD.
     */
    public List<SiteDTO> readableSites(RequestContext context) {
        Map<Long, SiteDTO> active = catalog.allSites(context).stream()
                .filter(site -> active(context, site.getCompanyId(), site.getStatus()))
                .collect(Collectors.toMap(SiteDTO::getId, site -> site));
        Set<Long> permitted = catalog.readAllSiteIds(context, active);
        return active.values().stream().filter(site -> permitted.contains(site.getId()))
                .sorted(Comparator.comparing(SiteDTO::getCode)).toList();
    }

    /**
     * Resolve đủ các mã site/kho và quyền tổng hợp. Tập rỗng hoặc thiếu mã không được biến thành query toàn công ty.
     */
    public Scope resolve(
            RequestContext context,
            Set<String> siteCodes,
            Set<String> warehouseCodes
    ) {
        Set<String> sitesRequested = InvToolInputUtils.codes(siteCodes, true);
        Set<String> warehousesRequested = InvToolInputUtils.codes(warehouseCodes, false);
        Map<String, SiteDTO> sites = catalog.sitesByCodes(context, sitesRequested);
        if (!sites.keySet().containsAll(sitesRequested) || sites.values().stream()
                .anyMatch(site -> !active(context, site.getCompanyId(), site.getStatus()))) {
            throw InvToolProblem.denied();
        }
        Set<Long> siteIds = sites.values().stream().map(SiteDTO::getId).collect(Collectors.toSet());
        if (!catalog.readAllSiteIds(context, siteIds).containsAll(siteIds)) {
            throw InvToolProblem.denied();
        }
        Map<String, WarehouseDTO> warehouses = catalog.warehousesByCodes(context, warehousesRequested);
        if (!warehouses.keySet().containsAll(warehousesRequested) || warehouses.values().stream()
                .anyMatch(warehouse -> !active(context, warehouse.getCompanyId(), warehouse.getStatus())
                        || !siteIds.contains(warehouse.getSiteId()))) {
            throw InvToolProblem.denied();
        }
        return new Scope(Set.copyOf(siteIds), warehouses.values().stream().map(WarehouseDTO::getId)
                .collect(Collectors.toSet()), Set.copyOf(sitesRequested), Set.copyOf(warehousesRequested));
    }

    /**
     * Resolve đủ mọi mã hàng active trong công ty; thiếu một mã thì dừng trước khi tra số liệu.
     */
    public Map<String, ItemDTO> items(RequestContext context, Set<String> itemCodes) {
        Set<String> requested = InvToolInputUtils.codes(itemCodes, true);
        Map<String, ItemDTO> items = catalog.itemsByCodes(context, requested);
        if (!items.keySet().containsAll(requested) || items.values().stream()
                .anyMatch(item -> !active(context, item.getCompanyId(), item.getStatus()))) {
            // Thiếu một mã cũng không trả kết quả một phần khiến agent hiểu đã tra đủ.
            throw InvToolProblem.noMatch();
        }
        return items;
    }

    /**
     * Kiểm company và trạng thái active của danh mục; không suy quyền chỉ từ việc mã tồn tại.
     */
    public boolean active(
            RequestContext context,
            Long companyId,
            Integer status
    ) {
        return Objects.equals(context.getCompanyId(), companyId) && Objects.equals(Constants.ENTITY_ACTIVE, status);
    }

    /**
     * Scope đã resolve và kiểm quyền; dùng ID nội bộ cho query, mã gốc cho bộ lọc hiển thị trong chat.
     */
    public record Scope(
            Set<Long> siteIds,
            Set<Long> warehouseIds,
            Set<String> siteCodes,
            Set<String> warehouseCodes
    ) {
    }
}
