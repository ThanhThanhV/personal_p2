package com.xdp.inv.wms.request.service;

import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class WmsRequestAllocationService {

    private final WmsRequestLineRepo requestLineRepo;
    private final ItemWarehouseRepo itemWarehouseRepo;
    private final ItemWarehouseAllocationRepo allocationRepo;

    public void reserve(RequestContext context, WmsRequestHeader header) {
        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndHeaderId(
                context.getCompanyId(), header.getId());
        validateLines(lines);

        List<ItemWarehouseAllocation> activeAllocations = allocationRepo
                .findAllByCompanyIdAndTypeAndHeaderIdAndStatus(
                        context.getCompanyId(),
                        ApplicationConstants.AllocationType.REQ_GI.getValue(),
                        header.getId(),
                        ApplicationConstants.STATUS_ACTIVE);
        if (!activeAllocations.isEmpty()) {
            return;
        }

        List<ItemWarehouse> stocks = loadStocks(context, lines);
        Map<StockDimension, List<ItemWarehouse>> stocksByDimension = stocks.stream()
                .collect(Collectors.groupingBy(StockDimension::of));
        List<ItemWarehouseAllocation> allocations = new ArrayList<>();

        for (WmsRequestLine line : lines) {
            reserveLine(context, line, stocksByDimension, allocations);
        }

        allocationRepo.saveAll(allocations);
        itemWarehouseRepo.saveAll(stocks);
    }

    public void release(RequestContext context, WmsRequestHeader header) {
        List<ItemWarehouseAllocation> allocations = allocationRepo
                .findAllByCompanyIdAndTypeAndHeaderIdAndStatus(
                        context.getCompanyId(),
                        ApplicationConstants.AllocationType.REQ_GI.getValue(),
                        header.getId(),
                        ApplicationConstants.STATUS_ACTIVE);
        if (allocations.isEmpty()) {
            return;
        }

        Set<Long> stockIds = allocations.stream()
                .map(ItemWarehouseAllocation::getItemWarehouseId)
                .collect(Collectors.toSet());
        Map<Long, ItemWarehouse> stocksById = itemWarehouseRepo.findAllById(stockIds).stream()
                .collect(Collectors.toMap(ItemWarehouse::getId, Function.identity()));

        for (ItemWarehouseAllocation allocation : allocations) {
            releaseAllocation(context, allocation, stocksById);
        }

        allocationRepo.saveAll(allocations);
        itemWarehouseRepo.saveAll(stocksById.values());
    }

    private List<ItemWarehouse> loadStocks(RequestContext context, List<WmsRequestLine> lines) {
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();

        for (WmsRequestLine line : lines) {
            itemIds.add(line.getItemId());
            siteIds.add(line.getSiteId());
            warehouseIds.add(line.getWarehouseId());
        }

        return itemWarehouseRepo.findForOutboundReservation(
                context.getCompanyId(), itemIds, siteIds, warehouseIds);
    }

    private void reserveLine(
            RequestContext context,
            WmsRequestLine line,
            Map<StockDimension, List<ItemWarehouse>> stocksByDimension,
            List<ItemWarehouseAllocation> allocations
    ) {
        BigDecimal remaining = line.getReqQuantity();
        List<ItemWarehouse> candidates = stocksByDimension.getOrDefault(
                StockDimension.of(line), List.of());

        for (ItemWarehouse stock : candidates) {
            if (line.getLocationId() != null
                    && !Objects.equals(line.getLocationId(), stock.getLocationId())) {
                continue;
            }

            BigDecimal reserved = safe(stock.getAvailable()).min(remaining);
            if (reserved.signum() <= 0) {
                continue;
            }

            allocations.add(ItemWarehouseAllocation.ofRequestGI(context, stock, line, reserved));
            stock.setAllocatedGi(safe(stock.getAllocatedGi()).add(reserved));
            recompute(stock);
            remaining = remaining.subtract(reserved);

            if (remaining.signum() == 0) {
                break;
            }
        }

        if (remaining.compareTo(ApplicationConstants.EPSILON) >= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
    }

    private void releaseAllocation(
            RequestContext context,
            ItemWarehouseAllocation allocation,
            Map<Long, ItemWarehouse> stocksById
    ) {
        ItemWarehouse stock = stocksById.get(allocation.getItemWarehouseId());
        if (stock != null) {
            stock.setAllocatedGi(safe(stock.getAllocatedGi())
                    .subtract(safe(allocation.getRemainingQuantity())));
            recompute(stock);
        }
        allocation.updateStateCanceled(context);
    }

    private void validateLines(List<WmsRequestLine> lines) {
        if (lines.isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_not_blank_lines);
        }
    }

    private void recompute(ItemWarehouse stock) {
        BigDecimal allocated = safe(stock.getAllocatedSo()).add(safe(stock.getAllocatedGi()));
        stock.setAllocated(allocated);
        stock.setAvailable(safe(stock.getOnHand()).subtract(allocated));
    }

    private BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private record StockDimension(Long itemId, Long siteId, Long warehouseId) {
        private static StockDimension of(ItemWarehouse stock) {
            return new StockDimension(stock.getItemId(), stock.getSiteId(), stock.getWarehouseId());
        }

        private static StockDimension of(WmsRequestLine line) {
            return new StockDimension(line.getItemId(), line.getSiteId(), line.getWarehouseId());
        }
    }
}
