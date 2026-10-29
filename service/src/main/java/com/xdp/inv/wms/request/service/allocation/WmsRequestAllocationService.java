package com.xdp.inv.wms.request.service.allocation;

import com.xdp.inv.model.ItemWarehouse;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingStockService;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InfoMessageDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static com.xdp.inv.utils.ValidateUtils.handleInfoMessages;

@Service
@RequiredArgsConstructor
@Transactional
public class WmsRequestAllocationService {

    private final WmsRequestLineRepo requestLineRepo;
    private final ItemWarehouseRepo itemWarehouseRepo;
    private final ItemWarehouseAllocationRepo allocationRepo;
    private final WmsRequestFulfillmentRepo fulfillmentRepo;
    private final WmsPickingStockService stockService;

    /** Kiem tra snapshot ton cho ban nhap, khong tao allocation hoac sua so du. */
    @Transactional(readOnly = true, noRollbackFor = BusinessException.class)
    public Map<Long, List<InfoMessageDTO>> validateDraftStock(
            RequestContext context,
            List<WmsRequestLine> lines,
            boolean showError
    ) {
        validateLines(lines);
        Set<Long> items = lines.stream().map(WmsRequestLine::getItemId).collect(Collectors.toSet());
        Set<Long> warehouses = lines.stream().map(WmsRequestLine::getWarehouseId).collect(Collectors.toSet());
        Set<Long> sites = lines.stream().map(WmsRequestLine::getSiteId).collect(Collectors.toSet());
        Map<StockDimension, BigDecimal> available = new HashMap<>();
        try (Stream<ItemWarehouse> stocks = itemWarehouseRepo.findByCompanyIdAndItemIdInAndWarehouseIdInAndSiteIdIn(
                context.getCompanyId(), items, warehouses, sites)) {
            stocks.filter(stock -> Objects.equals(stock.getStatus(), ApplicationConstants.STATUS_ACTIVE))
                    .forEach(stock -> available.merge(
                            StockDimension.of(stock), safe(stock.getAvailable()), BigDecimal::add));
        }
        Map<StockDimension, BigDecimal> requested = new HashMap<>();
        lines.forEach(line -> requested.merge(
                StockDimension.of(line), safe(line.getReqQuantity()), BigDecimal::add));
        Map<Long, List<InfoMessageDTO>> messages = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) {
            WmsRequestLine line = lines.get(i);
            StockDimension dimension = StockDimension.of(line);
            if (safe(line.getReqQuantity()).compareTo(ApplicationConstants.EPSILON) < 0) {
                handleInfoMessages(!showError, messages, line.getId() != null ? line.getId() : (long) i + 1,
                        "reqQuantity", ApplicationConstants.ValidationCode.invalid_request);
            } else if (requested.get(dimension).subtract(available.getOrDefault(dimension, BigDecimal.ZERO))
                    .compareTo(ApplicationConstants.EPSILON) >= 0) {
                handleInfoMessages(!showError, messages, line.getId() != null ? line.getId() : (long) i + 1,
                        "reqQuantity", ApplicationConstants.ValidationCode.wms_request_validate_not_enough_stock);
            }
        }
        if (!messages.isEmpty()) {
            return messages;
        }

        // Kiem tra toan bo nhu cau, khong cho so thuc hien/huy tu client lam giam luong can ton.
        List<WmsRequestLine> fullQuantityLines = lines.stream()
                .<WmsRequestLine>map(line -> WmsRequestLine.builder()
                        .id(line.getId())
                        .itemId(line.getItemId())
                        .siteId(line.getSiteId())
                        .warehouseId(line.getWarehouseId())
                        .locationId(line.getLocationId())
                        .lotId(line.getLotId())
                        .reqQuantity(line.getReqQuantity())
                        .build())
                .toList();
        Set<WmsRequestLine> lotShortages = new HashSet<>(stockService.findRequestLotShortages(context, fullQuantityLines));
        for (int i = 0; i < fullQuantityLines.size(); i++) {
            WmsRequestLine line = fullQuantityLines.get(i);
            if (lotShortages.contains(line)) {
                handleInfoMessages(!showError, messages, line.getId() != null ? line.getId() : (long) i + 1,
                        "reqQuantity", ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity);
            }
        }
        return messages;
    }

    public void reserve(RequestContext context, WmsRequestHeader header) {
        List<WmsRequestLine> lines;
        try (Stream<WmsRequestLine> stream = requestLineRepo
                .streamAllByCompanyIdAndHeaderId(
                        context.getCompanyId(),
                        header.getId()
                )) {
            lines = stream.toList();
        }
        validateLines(lines);
        stockService.validateRequestLots(context, lines);

        List<ItemWarehouseAllocation> activeAllocations;
        try (Stream<ItemWarehouseAllocation> stream = allocationRepo
                .streamAllByCompanyIdAndTypeAndHeaderIdAndStatus(
                        context.getCompanyId(),
                        ApplicationConstants.AllocationType.REQ_GI.getValue(),
                        header.getId(),
                        ApplicationConstants.STATUS_ACTIVE
                )) {
            activeAllocations = stream.toList();
        }
        if (!activeAllocations.isEmpty()) {
            return;
        }

        List<ItemWarehouse> stocks;
        try (Stream<ItemWarehouse> stream = itemWarehouseRepo
                .streamForOutboundReservation(
                        context.getCompanyId(),
                        header.getId()
                )) {
            stocks = stream.toList();
        }
        Map<StockDimension, List<ItemWarehouse>> stocksByDimension = stocks.stream()
                .collect(Collectors.groupingBy(StockDimension::of));
        List<ItemWarehouseAllocation> allocations = new ArrayList<>();

        for (WmsRequestLine line : lines) {
            reserveLine(context, line, stocksByDimension, allocations);
        }

        allocationRepo.saveAll(allocations);
        itemWarehouseRepo.saveAll(stocks);
    }

    public void validateRequestLots(RequestContext context, WmsRequestHeader header) {
        stockService.validateRequestLots(
                context, requestLineRepo.findByCompanyIdAndHeaderId(context.getCompanyId(), header.getId()));
    }

    public void release(RequestContext context, WmsRequestHeader header) {
        Set<String> activeStates = Set.of(
                ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                ApplicationConstants.WmsFulfillmentState.PICKING_PLANNED.name(),
                ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name()
        );

        boolean hasActiveClaim = fulfillmentRepo.existsByCompanyIdAndRequestHeaderIdAndStateIn(
                context.getCompanyId(),
                header.getId(),
                activeStates
        );

        if (hasActiveClaim) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_active_claim_exists
            );
        }

        List<ItemWarehouseAllocation> allocations;
        try (Stream<ItemWarehouseAllocation> stream = allocationRepo
                .streamAllByCompanyIdAndTypeAndHeaderIdAndStatus(
                        context.getCompanyId(),
                        ApplicationConstants.AllocationType.REQ_GI.getValue(),
                        header.getId(),
                        ApplicationConstants.STATUS_ACTIVE
                )) {
            allocations = stream.toList();
        }
        if (allocations.isEmpty()) {
            return;
        }

        Set<Long> stockIds = allocations.stream()
                .map(ItemWarehouseAllocation::getItemWarehouseId)
                .collect(Collectors.toSet());
        Map<Long, ItemWarehouse> stocksById;
        try (Stream<ItemWarehouse> stream = itemWarehouseRepo
                .findByCompanyIdAndIdIn(context.getCompanyId(), stockIds)) {
            stocksById = stream.collect(Collectors.toMap(
                    ItemWarehouse::getId,
                    Function.identity()
            ));
        }

        for (ItemWarehouseAllocation allocation : allocations) {
            releaseAllocation(context, allocation, stocksById);
        }

        allocationRepo.saveAll(allocations);
        itemWarehouseRepo.saveAll(stocksById.values());
    }

    /**
     * Áp dụng delta số lượng của amendment trong một transaction.
     *
     * <p>Giảm trước, tăng sau để phần vừa giải phóng có thể được dùng cho dòng
     * amendment mới mà không tạo cửa sổ sai lệch allocatedGi.</p>
     */
    public void applyQuantityChanges(
            RequestContext context,
            WmsRequestHeader header,
            Map<Long, BigDecimal> oldQuantityByLine
    ) {
        List<WmsRequestLine> lines;
        try (Stream<WmsRequestLine> stream = requestLineRepo
                .streamAllByCompanyIdAndHeaderId(
                        context.getCompanyId(),
                        header.getId()
                )) {
            lines = stream.toList();
        }

        List<ItemWarehouseAllocation> allocations;
        try (Stream<ItemWarehouseAllocation> stream = allocationRepo
                .streamAllByCompanyIdAndTypeAndHeaderIdAndStatus(
                        context.getCompanyId(),
                        ApplicationConstants.AllocationType.REQ_GI.getValue(),
                        header.getId(),
                        ApplicationConstants.STATUS_ACTIVE
                )) {
            allocations = new ArrayList<>(stream.toList());
        }

        List<ItemWarehouse> stocks;
        try (Stream<ItemWarehouse> stream = itemWarehouseRepo
                .streamForOutboundReservation(
                        context.getCompanyId(),
                        header.getId()
                )) {
            stocks = new ArrayList<>(stream.toList());
        }

        stockService.validateRequestLots(context, lines);

        Map<Long, ItemWarehouse> stockById = stocks.stream()
                .collect(Collectors.toMap(ItemWarehouse::getId, Function.identity()));
        Map<StockDimension, List<ItemWarehouse>> stocksByDimension = stocks.stream()
                .collect(Collectors.groupingBy(StockDimension::of));
        Map<Long, List<ItemWarehouseAllocation>> allocationsByLine = allocations.stream()
                .collect(Collectors.groupingBy(ItemWarehouseAllocation::getTransactionId));

        lines.stream()
                .filter(line -> safe(line.getReqQuantity()).compareTo(
                        safe(oldQuantityByLine.get(line.getId()))
                ) < 0)
                .forEach(line -> releaseLineDelta(
                        context,
                        line,
                        safe(oldQuantityByLine.get(line.getId()))
                                .subtract(safe(line.getReqQuantity())),
                        allocationsByLine.getOrDefault(line.getId(), List.of()),
                        stockById
                ));

        List<ItemWarehouseAllocation> createdAllocations = new ArrayList<>();

        lines.stream()
                .filter(line -> safe(line.getReqQuantity()).compareTo(
                        safe(oldQuantityByLine.get(line.getId()))
                ) > 0)
                .forEach(line -> reserveLineDelta(
                        context,
                        line,
                        safe(line.getReqQuantity())
                                .subtract(safe(oldQuantityByLine.get(line.getId()))),
                        stocksByDimension,
                        allocationsByLine,
                        createdAllocations
                ));

        allocations.addAll(createdAllocations);
        allocationRepo.saveAll(allocations);
        itemWarehouseRepo.saveAll(stocks);
    }

    /**
     * Giải phóng phần giữ còn lại khi đóng thiếu REQ-GI.
     *
     * @return tổng số lượng allocatedGi đã được giải phóng.
     */
    public BigDecimal releaseRemaining(
            RequestContext context,
            WmsRequestHeader header
    ) {
        List<ItemWarehouseAllocation> allocations;
        try (Stream<ItemWarehouseAllocation> stream = allocationRepo
                .streamAllByCompanyIdAndTypeAndHeaderIdAndStatus(
                        context.getCompanyId(),
                        ApplicationConstants.AllocationType.REQ_GI.getValue(),
                        header.getId(),
                        ApplicationConstants.STATUS_ACTIVE
                )) {
            allocations = new ArrayList<>(stream.toList());
        }

        Set<Long> stockIds = allocations.stream()
                .map(ItemWarehouseAllocation::getItemWarehouseId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouse> stockById;
        try (Stream<ItemWarehouse> stream = stockIds.isEmpty()
                ? Stream.empty()
                : itemWarehouseRepo.findByCompanyIdAndIdIn(
                        context.getCompanyId(),
                        stockIds
                )) {
            stockById = stream.collect(Collectors.toMap(
                    ItemWarehouse::getId,
                    Function.identity()
            ));
        }

        BigDecimal released = BigDecimal.ZERO;

        for (ItemWarehouseAllocation allocation : allocations) {
            BigDecimal quantity = safe(allocation.getRemainingQuantity());
            if (quantity.compareTo(ApplicationConstants.EPSILON) < 0) {
                continue;
            }

            ItemWarehouse stock = stockById.get(allocation.getItemWarehouseId());
            if (stock != null) {
                stock.setAllocatedGi(
                        safe(stock.getAllocatedGi()).subtract(quantity).max(BigDecimal.ZERO)
                );
                recompute(stock);
            }

            allocation.setReservedQuantity(
                    safe(allocation.getReservedQuantity()).subtract(quantity)
            );
            allocation.setRemainingQuantity(BigDecimal.ZERO);
            allocation.setState(ApplicationConstants.AllocationState.RELEASED.name());
            allocation.setUpdateBy(context.getRequester());
            allocation.setModifiedDate(context.getRequestTime());
            released = released.add(quantity);
        }

        allocationRepo.saveAll(allocations);
        itemWarehouseRepo.saveAll(stockById.values());
        return released;
    }

    /**
     * Điều chỉnh claim của GI sau khi variance được duyệt.
     */
    public void adjustVarianceClaim(
            RequestContext context,
            WmsRequestFulfillment fulfillment,
            BigDecimal newClaimedQuantity
    ) {
        Set<Long> allocationIds = Set.of(
                fulfillment.getRequestAllocationId(),
                fulfillment.getDocumentAllocationId()
        );

        Map<Long, ItemWarehouseAllocation> allocationById;
        try (Stream<ItemWarehouseAllocation> stream = allocationRepo
                .findByCompanyIdAndIdIn(context.getCompanyId(), allocationIds)) {
            allocationById = stream.collect(Collectors.toMap(
                    ItemWarehouseAllocation::getId,
                    Function.identity()
            ));
        }

        ItemWarehouseAllocation parent = allocationById.get(
                fulfillment.getRequestAllocationId()
        );
        ItemWarehouseAllocation child = allocationById.get(
                fulfillment.getDocumentAllocationId()
        );

        if (parent == null || child == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .item_warehouse_allocation_validate_invalid_parent
            );
        }

        BigDecimal current = safe(fulfillment.getClaimedQuantity());
        BigDecimal delta = newClaimedQuantity.subtract(current);

        if (delta.compareTo(ApplicationConstants.EPSILON) > 0) {
            ItemWarehouse stock;
            try (Stream<ItemWarehouse> stream = itemWarehouseRepo
                    .findByCompanyIdAndIdIn(
                            context.getCompanyId(),
                            Set.of(parent.getItemWarehouseId())
                    )) {
                stock = stream.findFirst().orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_request_validate_not_enough_stock
                ));
            }

            if (safe(stock.getAvailable()).compareTo(delta) < 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_request_validate_not_enough_stock
                );
            }

            stock.setAllocatedGi(safe(stock.getAllocatedGi()).add(delta));
            recompute(stock);
            itemWarehouseRepo.save(stock);

            parent.setReservedQuantity(safe(parent.getReservedQuantity()).add(delta));
            parent.setExecutedQuantity(safe(parent.getExecutedQuantity()).add(delta));
            child.setReservedQuantity(safe(child.getReservedQuantity()).add(delta));
            child.setRemainingQuantity(safe(child.getRemainingQuantity()).add(delta));
        } else if (delta.compareTo(ApplicationConstants.EPSILON.negate()) < 0) {
            BigDecimal returned = delta.abs();

            parent.setExecutedQuantity(
                    safe(parent.getExecutedQuantity()).subtract(returned).max(BigDecimal.ZERO)
            );
            parent.setRemainingQuantity(
                    safe(parent.getRemainingQuantity()).add(returned)
            );
            child.setReservedQuantity(
                    safe(child.getReservedQuantity()).subtract(returned).max(BigDecimal.ZERO)
            );
            child.setRemainingQuantity(
                    safe(child.getRemainingQuantity()).subtract(returned).max(BigDecimal.ZERO)
            );
        }

        allocationRepo.saveAll(List.of(parent, child));
    }

    private void releaseLineDelta(
            RequestContext context,
            WmsRequestLine line,
            BigDecimal quantity,
            List<ItemWarehouseAllocation> allocations,
            Map<Long, ItemWarehouse> stockById
    ) {
        BigDecimal remaining = quantity;
        List<ItemWarehouseAllocation> candidates = allocations.stream()
                .filter(this::isActiveRequestAllocation)
                .sorted(Comparator.comparing(ItemWarehouseAllocation::getId).reversed())
                .toList();

        for (ItemWarehouseAllocation allocation : candidates) {
            BigDecimal released = safe(allocation.getRemainingQuantity()).min(remaining);
            if (released.signum() <= 0) {
                continue;
            }

            allocation.setReservedQuantity(
                    safe(allocation.getReservedQuantity()).subtract(released)
            );
            allocation.setRemainingQuantity(
                    safe(allocation.getRemainingQuantity()).subtract(released)
            );

            if (safe(allocation.getRemainingQuantity())
                    .compareTo(ApplicationConstants.EPSILON) < 0) {
                allocation.setState(
                        safe(allocation.getExecutedQuantity()).signum() > 0
                                ? ApplicationConstants.AllocationState.CONFIRMED.name()
                                : ApplicationConstants.AllocationState.RELEASED.name()
                );
            }

            ItemWarehouse stock = stockById.get(allocation.getItemWarehouseId());
            if (stock != null) {
                stock.setAllocatedGi(
                        safe(stock.getAllocatedGi()).subtract(released).max(BigDecimal.ZERO)
                );
                recompute(stock);
            }

            remaining = remaining.subtract(released);
            if (remaining.compareTo(ApplicationConstants.EPSILON) < 0) {
                break;
            }
        }

        if (remaining.compareTo(ApplicationConstants.EPSILON) >= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_outbound_validate_quantity_below_claimed,
                    line.getId()
            );
        }
    }

    private void reserveLineDelta(
            RequestContext context,
            WmsRequestLine line,
            BigDecimal quantity,
            Map<StockDimension, List<ItemWarehouse>> stocksByDimension,
            Map<Long, List<ItemWarehouseAllocation>> allocationsByLine,
            List<ItemWarehouseAllocation> createdAllocations
    ) {
        BigDecimal remaining = quantity;
        List<ItemWarehouseAllocation> lineAllocations = allocationsByLine
                .computeIfAbsent(line.getId(), ignored -> new ArrayList<>());

        for (ItemWarehouse stock : reservationCandidates(line, stocksByDimension)) {
            BigDecimal reserved = safe(stock.getAvailable()).min(remaining);
            if (reserved.signum() <= 0) {
                continue;
            }

            ItemWarehouseAllocation allocation = lineAllocations.stream()
                    .filter(this::isActiveRequestAllocation)
                    .filter(candidate -> Objects.equals(
                            candidate.getItemWarehouseId(),
                            stock.getId()
                    ))
                    .findFirst()
                    .orElse(null);

            if (allocation == null) {
                allocation = ItemWarehouseAllocation.ofRequestGI(
                        context,
                        stock,
                        line,
                        reserved
                );
                lineAllocations.add(allocation);
                createdAllocations.add(allocation);
            } else {
                allocation.setReservedQuantity(
                        safe(allocation.getReservedQuantity()).add(reserved)
                );
                allocation.setRemainingQuantity(
                        safe(allocation.getRemainingQuantity()).add(reserved)
                );
                allocation.setState(ApplicationConstants.AllocationState.HOLD.name());
            }

            stock.setAllocatedGi(safe(stock.getAllocatedGi()).add(reserved));
            recompute(stock);
            remaining = remaining.subtract(reserved);

            if (remaining.compareTo(ApplicationConstants.EPSILON) < 0) {
                break;
            }
        }

        if (remaining.compareTo(ApplicationConstants.EPSILON) >= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_not_enough_stock,
                    line.getId()
            );
        }
    }

    private boolean isActiveRequestAllocation(ItemWarehouseAllocation allocation) {
        return Set.of(
                ApplicationConstants.AllocationState.HOLD.name(),
                ApplicationConstants.AllocationState.CONFIRMED.name()
        ).contains(allocation.getState());
    }

    private void reserveLine(
            RequestContext context,
            WmsRequestLine line,
            Map<StockDimension, List<ItemWarehouse>> stocksByDimension,
            List<ItemWarehouseAllocation> allocations
    ) {
        BigDecimal remaining = safe(line.getReqQuantity());

        if (remaining.compareTo(ApplicationConstants.EPSILON) < 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.invalid_request
            );
        }
        List<ItemWarehouse> candidates = reservationCandidates(line, stocksByDimension);

        for (ItemWarehouse stock : candidates) {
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
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_not_enough_stock
            );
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
                    .subtract(safe(allocation.getRemainingQuantity()))
                    .max(BigDecimal.ZERO));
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
        BigDecimal allocated = safe(stock.getAllocatedSo())
                .add(safe(stock.getAllocatedGi()))
                .add(safe(stock.getAllocatedTransfer()));
        stock.setAllocated(allocated);
        stock.setAvailable(safe(stock.getOnHand()).subtract(allocated));
    }

    private BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    /**
     * Chọn đúng bucket tồn chính thức cho REQ-GI.
     *
     * <p>{@code WmsRequestLine.locationId} luôn mang nghĩa vị trí của
     * {@code item_warehouse}, không phải vị trí vật lý trong {@code item_location}.
     * Vì vậy yêu cầu cấp kho phải để locationId = null; yêu cầu cấp vị trí phải
     * truyền đúng locationId của bucket tồn. Không fallback giữa hai cấp vì cùng
     * một payload không được phép đổi nghĩa theo dữ liệu tồn tại tại thời điểm duyệt.</p>
     */
    private List<ItemWarehouse> reservationCandidates(
            WmsRequestLine line,
            Map<StockDimension, List<ItemWarehouse>> stocksByDimension
    ) {
        return stocksByDimension.getOrDefault(
                StockDimension.of(line),
                List.of()
        );
    }

    private record StockDimension(Long itemId, Long siteId, Long warehouseId, Long locationId) {
        private static StockDimension of(ItemWarehouse stock) {
            return new StockDimension(stock.getItemId(), stock.getSiteId(), stock.getWarehouseId(), stock.getLocationId());
        }

        private static StockDimension of(WmsRequestLine line) {
            return new StockDimension(line.getItemId(), line.getSiteId(), line.getWarehouseId(), line.getLocationId());
        }
    }
}
