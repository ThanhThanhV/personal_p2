package com.xdp.inv.service.stock;

import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest;
import com.xdp.inv.dto.request.StockLimitAvailabilityRequest;
import com.xdp.inv.dto.response.StockLimitAvailabilityRow;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.custom.ItemWarehouseAvailabilityRepo;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import java.util.ArrayList;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.BeanUtils;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class StockLimitAvailabilityService {
    private final ItemWarehouseAvailabilityRepo repository;
    private final MdInventoryCatalog catalog;

    public List<StockLimitAvailabilityRow> search(RequestContext context, StockLimitAvailabilityRequest request) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0 || request == null
                || request.getItemCodes() == null || request.getItemCodes().isEmpty()
                || ValidateUtils.invalidCodes(request.getItemCodes(), 500)
                || ValidateUtils.invalidCodes(request.getSiteCodes(), 500)
                || ValidateUtils.invalidCodes(request.getWarehouseCodes(), 500)) {
            throw new BusinessException(ValidationCode.request_invalid);
        }
        Instant toDate = ValidateUtils.availabilityToDate(request.getFromDate(), request.getToDate(),
                context.getRequestTime());
        Map<Long, ItemDTO> items = catalog.itemsByCodes(context, request.getItemCodes()).values().stream()
                .collect(Collectors.toMap(ItemDTO::getId, Function.identity()));
        Map<Long, SiteDTO> sites = catalog.sitesByCodes(context, request.getSiteCodes()).values().stream()
                .collect(Collectors.toMap(SiteDTO::getId, Function.identity()));
        Map<Long, WarehouseDTO> warehouses = catalog.warehousesByCodes(context, request.getWarehouseCodes())
                .values().stream().collect(Collectors.toMap(WarehouseDTO::getId, Function.identity()));
        if (items.isEmpty() || (ObjectUtils.isNotEmpty(request.getSiteCodes()) && sites.isEmpty())
                || (ObjectUtils.isNotEmpty(request.getWarehouseCodes()) && warehouses.isEmpty())) {
            return List.of();
        }
        ItemWarehouseAvailabilityListRequest filter = new ItemWarehouseAvailabilityListRequest();
        filter.setItemIds(items.keySet());
        filter.setSiteIds(sites.keySet());
        filter.setWarehouseIds(warehouses.keySet());
        filter.setFromDate(request.getFromDate());
        filter.setToDate(toDate);
        // Có ngày: tồn cuối kỳ gồm cả số dư đầu kỳ; giữ và ngưỡng vẫn lấy hiện tại.
        List<ItemWarehouseAvailabilityRow> stock = repository.list(context.getCompanyId(), filter,
                toDate, toDate != null).getContent();
        if (stock.isEmpty()) {
            return List.of();
        }
        if (ObjectUtils.isEmpty(request.getSiteCodes())) {
            sites = catalog.sitesByIds(context, stock.stream().map(ItemWarehouseAvailabilityRow::getSiteId)
                    .filter(Objects::nonNull).collect(Collectors.toSet()));
        }
        if (ObjectUtils.isEmpty(request.getWarehouseCodes())) {
            warehouses = catalog.warehousesByIds(context, stock.stream()
                    .map(ItemWarehouseAvailabilityRow::getWarehouseId)
                    .filter(Objects::nonNull).collect(Collectors.toSet()));
        }
        Map<Long, WarehouseLocationDTO> locations = catalog.locationsByIds(context, stock.stream()
                .map(ItemWarehouseAvailabilityRow::getLocationId).filter(Objects::nonNull).collect(Collectors.toSet()));
        List<StockLimitAvailabilityRow> result = new ArrayList<>();
        // Metadata nạp theo batch trước vòng map; không tổng hợp hoặc so sánh Min/Max.
        for (ItemWarehouseAvailabilityRow source : stock) {
            ItemDTO item = items.get(source.getItemId());
            SiteDTO site = sites.get(source.getSiteId());
            WarehouseDTO warehouse = warehouses.get(source.getWarehouseId());
            WarehouseLocationDTO location = source.getLocationId() == null
                    ? null : locations.get(source.getLocationId());
            StockLimitAvailabilityRow row = new StockLimitAvailabilityRow();
            BeanUtils.copyProperties(source, row);
            row.setItemCode(item.getCode());
            row.setItemName(item.getName());
            row.setMinOnHand(item.getMinOnHand());
            row.setMaxOnHand(item.getMaxOnHand());
            row.setMinMaxUnit(item.getUnit());
            if (row.getUnit() == null) {
                row.setUnit(item.getUnit());
            }
            row.setSiteCode(site == null ? null : site.getCode());
            row.setSiteName(site == null ? null : site.getName());
            row.setWarehouseCode(warehouse == null ? null : warehouse.getCode());
            row.setWarehouseName(warehouse == null ? null : warehouse.getName());
            row.setLocationCode(location == null ? null : location.getCode());
            row.setLocationName(location == null ? null : location.getName());
            result.add(row);
        }
        return result;
    }

}
