package com.xdp.inv.mcp.service;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.dto.InvChatPage;
import com.xdp.inv.mcp.dto.InvChatTrace.Lot;
import com.xdp.inv.mcp.dto.InvChatTrace.Lots;
import com.xdp.inv.mcp.dto.InvChatTrace.Serial;
import com.xdp.inv.mcp.dto.InvChatTrace.Serials;
import com.xdp.inv.mcp.repository.InvLotQueryRepository;
import com.xdp.inv.mcp.support.InvQueryScope;
import com.xdp.inv.mcp.support.InvQueryScope.Scope;
import com.xdp.inv.mcp.utils.InvToolInputUtils;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.serial.query.SerialQueryHandler;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Tra lô bằng query có phân trang và serial bằng handler hiện hữu.
 * Danh mục được bổ sung theo batch; các bộ lọc quyền được áp dụng trước khi đọc dữ liệu.
 */
@Service
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = InvMcpConstants.Properties.SERVER_PREFIX, name = InvMcpConstants.Properties.ENABLED,
        havingValue = InvMcpConstants.TRUE)
public class InvTraceQueryService {
    private final InvQueryScope scopes;
    private final MdInventoryCatalog catalog;
    private final InvLotQueryRepository lots;
    private final SerialQueryHandler serials;

    /**
     * Lọc HSD (expiredAfter, expiredOnOrBefore] tại DB trước paging; remainingQuantity khác khả dụng sau giữ.
     */
    public Lots lots(
            RequestContext context,
            Set<String> siteCodes,
            Set<String> warehouseCodes,
            Set<String> itemCodes,
            String expiredAfter,
            String expiredOnOrBefore,
            boolean remainingOnly,
            Integer page,
            Integer size
    ) {
        PageRequest paging = InvToolInputUtils.page(page, size);
        Instant expiry = InvToolInputUtils.instant(expiredOnOrBefore);
        Instant expiryAfter = InvToolInputUtils.instant(expiredAfter);
        InvToolInputUtils.range(expiryAfter, expiry);
        Scope scope = scopes.resolve(context, siteCodes, warehouseCodes);
        Set<Long> itemIds = scopes.items(context, itemCodes).values().stream()
                .map(ItemDTO::getId).collect(Collectors.toSet());
        Page<LotMaster> result = lots.search(context.getCompanyId(), scope.siteIds(), itemIds,
                scope.warehouseIds().isEmpty() ? Set.of(0L) : scope.warehouseIds(), scope.warehouseIds().isEmpty(),
                expiryAfter, expiry, remainingOnly, paging);
        List<Lot> rows = result.getContent().stream().map(this::lot).toList();
        catalog.enrichDimensions(context, rows);
        return new Lots(context.getRequestTime(), expiryAfter, expiry, scope.siteCodes(), scope.warehouseCodes(),
                InvChatPage.of(rows, result.getNumber(), result.getSize(), result.getTotalElements()));
    }

    /**
     * Tra serial tại site/kho hiện tại theo quyền, không trả lịch sử của site ngoài scope.
     */
    public Serials serials(
            RequestContext context,
            Set<String> siteCodes,
            Set<String> warehouseCodes,
            String keyword,
            Integer page,
            Integer size
    ) {
        PageRequest paging = InvToolInputUtils.page(page, size);
        String query = InvToolInputUtils.text(keyword, true);
        Scope scope = scopes.resolve(context, siteCodes, warehouseCodes);
        SerialFilter filter = new SerialFilter();
        filter.setKeyword(query);
        filter.setSiteIds(List.copyOf(scope.siteIds()));
        filter.setWarehouseIds(List.copyOf(scope.warehouseIds()));
        Page<SerialSummaryResponse> result = serials.search(context, filter, paging);
        List<Serial> rows = result.getContent().stream().map(row -> new Serial(row.getSerialCode(),
                row.getSupplierSerialCode(), row.getItemCode(), row.getItemName(), row.getSiteCode(),
                row.getWarehouseCode(), row.getLocationCode(), row.getLotCode(), row.getState(),
                row.getLifecycleStatus(),
                row.getInStock(), row.getReserved())).toList();
        return new Serials(context.getRequestTime(), scope.siteCodes(), scope.warehouseCodes(),
                InvChatPage.of(rows, result.getNumber(), result.getSize(), result.getTotalElements()));
    }

    private Lot lot(LotMaster source) {
        Lot row = new Lot();
        row.setLotId(source.getId());
        row.setLotCode(source.getCode());
        row.setItemId(source.getItemId());
        row.setSiteId(source.getSiteId());
        row.setWarehouseId(source.getWarehouseId());
        row.setLocationId(source.getLocationId());
        row.setReceivedQuantity(source.getQuantity());
        row.setRemainingQuantity(source.getAvailable());
        row.setUnit(source.getUnit());
        row.setReceivedAt(source.getReceiverDate());
        row.setExpiredAt(source.getExpiredDate());
        return row;
    }
}
