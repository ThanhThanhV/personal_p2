package com.xdp.inv.wms.request.service.transfer;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Điều phối reservation, claim và fulfillment giữa REQ-TRANSFER với chứng từ TRANSFER V2.
 *
 * <p>Service chỉ chuyển quyền giữ tồn. Nó không ghi sổ lot, giá vốn hoặc
 * {@code item_location}; các phần đó thuộc calculation và Transfer task.</p>
 */
@Service
@RequiredArgsConstructor
public class WmsTransferRequestExecutionService {

    private static final Set<String> ACTIVE_ALLOCATION_STATES = Set.of(
            ApplicationConstants.AllocationState.HOLD.name(),
            ApplicationConstants.AllocationState.CONFIRMED.name()
    );

    private final WmsRequestHeaderRepo requestHeaderRepo;

    private final WmsRequestLineRepo requestLineRepo;

    private final WmsRequestFulfillmentRepo fulfillmentRepo;

    private final ItemWarehouseAllocationRepo allocationRepo;

    private final ItemWarehouseRepo itemWarehouseRepo;

    private final LotMasterRepo lotMasterRepo;

    private final LotTransactionRepo lotTransactionRepo;

    /** Giữ tồn nguồn khi REQ-TRANSFER được gửi duyệt. */
    @Transactional
    public void reserve(RequestContext context, WmsRequestHeader header) {
        List<WmsRequestLine> lines = loadRequestLines(context, header.getId());
        if (CollectionUtils.isEmpty(lines)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_not_blank_lines
            );
        }

        List<ItemWarehouseAllocation> existing = loadRequestAllocations(
                context,
                header.getId()
        );
        if (!existing.isEmpty()) {
            return;
        }

        Set<Long> lotIds = lines.stream()
                .map(WmsRequestLine::getLotId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, LotMaster> lotsById = loadLots(context, lotIds);
        validateLotAvailability(context, lines, lotsById, lotIds);

        List<ItemWarehouse> stocks;
        try (Stream<ItemWarehouse> stream = itemWarehouseRepo
                .streamForOutboundReservation(context.getCompanyId(), header.getId())) {
            stocks = new ArrayList<>(stream.toList());
        }

        Map<StockDimension, List<ItemWarehouse>> stocksByDimension = stocks.stream()
                .collect(Collectors.groupingBy(StockDimension::of));
        List<ItemWarehouseAllocation> allocations = new ArrayList<>();

        for (WmsRequestLine line : lines) {
            validateRequestLine(line, line.getLotId() == null
                    ? null : lotsById.get(line.getLotId()));
            reserveLine(context, line, stocksByDimension, allocations);
        }

        allocationRepo.saveAll(allocations);
        itemWarehouseRepo.saveAll(stocks);
    }

    /** Giải phóng phần tồn chưa claim khi request bị từ chối hoặc hủy. */
    @Transactional
    public void release(RequestContext context, WmsRequestHeader header) {
        boolean hasActiveClaim = fulfillmentRepo
                .existsByCompanyIdAndRequestHeaderIdAndStateIn(
                        context.getCompanyId(),
                        header.getId(),
                        Set.of(
                                ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                                ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                                ApplicationConstants.WmsFulfillmentState.PICKED.name()
                        )
                );
        if (hasActiveClaim) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_request_validate_active_claim_exists
            );
        }

        List<ItemWarehouseAllocation> allocations = loadRequestAllocations(
                context,
                header.getId()
        );
        if (allocations.isEmpty()) {
            return;
        }

        Set<Long> stockIds = allocations.stream()
                .map(ItemWarehouseAllocation::getItemWarehouseId)
                .collect(Collectors.toSet());
        Map<Long, ItemWarehouse> stocksById = loadStocks(context, stockIds);

        for (ItemWarehouseAllocation allocation : allocations) {
            BigDecimal quantity = safe(allocation.getRemainingQuantity());
            ItemWarehouse stock = stocksById.get(allocation.getItemWarehouseId());

            if (stock == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .item_warehouse_allocation_validate_invalid_parent
                );
            }

            if (quantity.signum() > 0) {
                releaseStockHold(stock, quantity);
            }

            allocation.updateStateCanceled(context);
        }

        allocationRepo.saveAll(allocations);
        itemWarehouseRepo.saveAll(stocksById.values());
    }

    /**
     * Claim phần giữ của REQ-TRANSFER cho các vế nguồn của một TRN.
     * Gọi trong cùng transaction gửi duyệt TRANSFER và dưới Redis multi-lock.
     */
    @Transactional
    public void claim(RequestContext context, InvHeader transferHeader) {
        // Một TRANSFER mang mã yêu cầu không được âm thầm đi nhánh DIRECT:
        // nhánh đó sẽ ghi tồn mà bỏ qua allocation cha đang giữ hàng.
        if (transferHeader != null
                && ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equals(transferHeader.getTransaction())
                && transferHeader.getRefCode() != null
                && transferHeader.getRefCode().startsWith(
                        ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode())
                && !ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(transferHeader.getRequestSourceType())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        if (!isWmsRequestTransfer(transferHeader)) {
            return;
        }

        List<LotTransaction> transactions = loadTransferTransactions(
                context,
                transferHeader.getId()
        );
        List<LotTransaction> sources = transactions.stream()
                .filter(this::isSource)
                .toList();
        if (sources.isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.inv_header_validate_required_lot_transaction
            );
        }

        Map<String, LotTransaction> targetsByRefCode = transactions.stream()
                .filter(this::isTarget)
                .collect(Collectors.toMap(
                        LotTransaction::getRefCode,
                        Function.identity(),
                        (left, right) -> left
                ));
        Set<Long> requestLineIds = sources.stream()
                .map(LotTransaction::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, WmsRequestLine> requestLinesById = loadRequestLines(
                context,
                requestLineIds
        );
        Set<Long> requestHeaderIds = requestLinesById.values().stream()
                .map(WmsRequestLine::getHeaderId)
                .collect(Collectors.toSet());
        Map<Long, WmsRequestHeader> requestHeadersById = loadRequestHeaders(
                context,
                requestHeaderIds
        );

        Map<Long, List<ItemWarehouseAllocation>> parentsByLine;
        try (Stream<ItemWarehouseAllocation> stream = allocationRepo.findData(
                        context.getCompanyId(),
                        Set.of(-1L),
                        requestLineIds,
                        ApplicationConstants.AllocationType.REQ_TRANSFER.getValue(),
                        Set.of(
                                ApplicationConstants.AllocationState.CANCELLED.name(),
                                ApplicationConstants.AllocationState.RELEASED.name()
                        )
                )) {
            parentsByLine = stream
                    .sorted(Comparator.comparing(ItemWarehouseAllocation::getId))
                    .collect(Collectors.groupingBy(
                        ItemWarehouseAllocation::getTransactionId,
                        LinkedHashMap::new,
                        Collectors.toList()
                    ));
        }

        Set<Long> sourceIds = sources.stream()
                .map(LotTransaction::getId)
                .collect(Collectors.toSet());
        Set<Long> alreadyClaimedSourceIds;
        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndLotTransactionIdIn(
                        context.getCompanyId(),
                        sourceIds
                )) {
            alreadyClaimedSourceIds = stream
                    .filter(this::isActiveTransferFulfillment)
                    .map(WmsRequestFulfillment::getLotTransactionId)
                    .collect(Collectors.toSet());
        }

        List<ItemWarehouseAllocation> parents = new ArrayList<>();
        List<ItemWarehouseAllocation> children = new ArrayList<>();
        List<WmsRequestFulfillment> fulfillments = new ArrayList<>();

        for (LotTransaction source : sources) {
            if (alreadyClaimedSourceIds.contains(source.getId())) {
                continue;
            }

            WmsRequestLine requestLine = requestLinesById.get(source.getRefId());
            WmsRequestHeader requestHeader = requestLine != null
                    ? requestHeadersById.get(requestLine.getHeaderId())
                    : null;
            LotTransaction target = targetsByRefCode.get(source.getRefCode());

            validateClaimReference(
                    transferHeader,
                    source,
                    target,
                    requestHeader,
                    requestLine
            );

            List<ItemWarehouseAllocation> parentAllocations = parentsByLine
                    .getOrDefault(requestLine.getId(), List.of());
            BigDecimal remainingClaim = safe(source.getQuantity());
            BigDecimal availableToClaim = parentAllocations.stream()
                    .map(ItemWarehouseAllocation::getRemainingQuantity)
                    .map(this::safe)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            if (remainingClaim.compareTo(ApplicationConstants.EPSILON) < 0
                    || remainingClaim.compareTo(
                    availableToClaim.add(ApplicationConstants.EPSILON)
            ) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .wms_fulfillment_validate_exceed_remaining
                );
            }

            for (ItemWarehouseAllocation parent : parentAllocations) {
                if (remainingClaim.compareTo(ApplicationConstants.EPSILON) < 0) {
                    break;
                }

                BigDecimal claimed = remainingClaim.min(
                        safe(parent.getRemainingQuantity())
                );
                if (claimed.compareTo(ApplicationConstants.EPSILON) < 0) {
                    continue;
                }

                claimParent(parent, claimed);
                ItemWarehouseAllocation child = ItemWarehouseAllocation.ofTransfer(
                        context,
                        parent,
                        transferHeader,
                        source,
                        claimed
                );

                parents.add(parent);
                children.add(child);
                fulfillments.add(WmsRequestFulfillment.claimedTransfer(
                        context,
                        requestHeader.getId(),
                        requestLine.getId(),
                        parent,
                        transferHeader,
                        source,
                        child,
                        claimed
                ));
                remainingClaim = remainingClaim.subtract(claimed);
            }
        }

        allocationRepo.saveAll(parents);
        allocationRepo.saveAll(children);
        fulfillmentRepo.saveAll(fulfillments);
    }

    /** Trả claim về REQ-TRANSFER khi TRANSFER nháp/chờ duyệt bị hủy. */
    @Transactional
    public void cancelClaim(RequestContext context, Long transferHeaderId) {
        List<WmsRequestFulfillment> fulfillments = loadTransferFulfillments(
                context,
                transferHeaderId
        ).stream()
                .filter(link -> Set.of(
                        ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                        ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                        ApplicationConstants.WmsFulfillmentState.PICKED.name()
                ).contains(link.getState()))
                .toList();
        if (fulfillments.isEmpty()) {
            return;
        }

        Set<Long> parentIds = fulfillments.stream()
                .map(WmsRequestFulfillment::getRequestAllocationId)
                .collect(Collectors.toSet());
        Set<Long> childIds = fulfillments.stream()
                .map(WmsRequestFulfillment::getDocumentAllocationId)
                .collect(Collectors.toSet());
        Map<Long, ItemWarehouseAllocation> parents = loadAllocations(
                context,
                parentIds
        );
        Map<Long, ItemWarehouseAllocation> children = loadAllocations(
                context,
                childIds
        );

        for (WmsRequestFulfillment fulfillment : fulfillments) {
            BigDecimal quantity = safe(fulfillment.getClaimedQuantity());
            ItemWarehouseAllocation parent = parents.get(
                    fulfillment.getRequestAllocationId()
            );
            ItemWarehouseAllocation child = children.get(
                    fulfillment.getDocumentAllocationId()
            );

            if (parent != null) {
                parent.setExecutedQuantity(
                        safe(parent.getExecutedQuantity()).subtract(quantity)
                                .max(BigDecimal.ZERO)
                );
                parent.setRemainingQuantity(
                        safe(parent.getRemainingQuantity()).add(quantity)
                );
                updateAllocationState(parent);
            }
            if (child != null) {
                child.updateStateCanceled(context);
            }

            fulfillment.setState(
                    ApplicationConstants.WmsFulfillmentState.CANCELLED.name()
            );
            touch(context, fulfillment);
        }

        allocationRepo.saveAll(parents.values());
        allocationRepo.saveAll(children.values());
        fulfillmentRepo.saveAll(fulfillments);
    }

    /**
     * Hoàn thành fulfillment sau khi calculation TRANSFER đã ghi sổ thành công.
     * Gán lại tiến độ từ tổng ledger để retry không cộng trùng.
     */
    @Transactional
    public void complete(RequestContext context, Long transferHeaderId) {
        List<WmsRequestFulfillment> fulfillments = loadTransferFulfillments(
                context,
                transferHeaderId
        );
        List<WmsRequestFulfillment> claimed = fulfillments.stream()
                .filter(link -> Set.of(
                        ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                        ApplicationConstants.WmsFulfillmentState.PICKED.name()
                ).contains(link.getState()))
                .toList();

        if (!claimed.isEmpty()) {
            Set<Long> childIds = claimed.stream()
                    .map(WmsRequestFulfillment::getDocumentAllocationId)
                    .collect(Collectors.toSet());
            Map<Long, ItemWarehouseAllocation> children = loadAllocations(
                    context,
                    childIds
            );
            Set<Long> stockIds = children.values().stream()
                    .map(ItemWarehouseAllocation::getItemWarehouseId)
                    .collect(Collectors.toSet());
            Map<Long, ItemWarehouse> stocks = loadStocks(context, stockIds);

            for (WmsRequestFulfillment fulfillment : claimed) {
                BigDecimal quantity = safe(fulfillment.getClaimedQuantity());
                ItemWarehouseAllocation child = children.get(
                        fulfillment.getDocumentAllocationId()
                );
                if (child == null) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode
                                    .item_warehouse_allocation_validate_invalid_parent
                    );
                }

                ItemWarehouse stock = stocks.get(child.getItemWarehouseId());
                if (stock == null) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode
                                    .wms_request_validate_not_enough_stock
                    );
                }

                releaseStockHold(stock, quantity);

                child.setExecutedQuantity(quantity);
                child.setRemainingQuantity(BigDecimal.ZERO);
                child.setState(ApplicationConstants.AllocationState.RELEASED.name());
                fulfillment.setTransferredQuantity(quantity);
                fulfillment.setState(
                        ApplicationConstants.WmsFulfillmentState.TRANSFERRED.name()
                );
                touch(context, fulfillment);
            }

            allocationRepo.saveAll(children.values());
            itemWarehouseRepo.saveAll(stocks.values());
            fulfillmentRepo.saveAll(claimed);
        }

        updateRequestProgress(context, fulfillments);
    }

    /** Tổng claim đang hoạt động theo request line, dùng cho API tham chiếu. */
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> loadActiveClaimByRequestLine(
            RequestContext context,
            List<WmsRequestLine> lines
    ) {
        Set<Long> lineIds = lines.stream()
                .map(WmsRequestLine::getId)
                .collect(Collectors.toSet());
        return loadActiveClaimByRequestLineIds(context, lineIds);
    }

    /** Biến thể theo ID để API detail không phải đọc lại request line lần thứ hai. */
    @Transactional(readOnly = true)
    public Map<Long, BigDecimal> loadActiveClaimByRequestLineIds(
            RequestContext context,
            Set<Long> lineIds
    ) {
        if (lineIds.isEmpty()) {
            return Map.of();
        }

        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndRequestLineIdIn(
                        context.getCompanyId(),
                        lineIds
                )) {
            return stream
                    .filter(link -> ApplicationConstants.TransactionType.TRANSFER.getValue()
                            .equals(link.getDocumentType()))
                    .filter(link -> Set.of(
                            ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                            ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                            ApplicationConstants.WmsFulfillmentState.PICKED.name()
                    ).contains(link.getState()))
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getRequestLineId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    link -> safe(link.getClaimedQuantity()),
                                    BigDecimal::add
                            )
                    ));
        }
    }

    private void validateLotAvailability(
            RequestContext context,
            List<WmsRequestLine> lines,
            Map<Long, LotMaster> lotsById,
            Set<Long> lotIds
    ) {
        if (lotIds.isEmpty()) {
            return;
        }
        Map<Long, BigDecimal> requestedByLot = lines.stream()
                .filter(line -> line.getLotId() != null)
                .collect(Collectors.toMap(
                        WmsRequestLine::getLotId,
                        line -> safe(line.getReqQuantity()),
                        BigDecimal::add
                ));
        Map<Long, BigDecimal> heldByLot = allocationRepo
                .sumActiveRemainingByLot(
                        context.getCompanyId(),
                        lotIds,
                        ApplicationConstants.AllocationType.REQ_TRANSFER.getValue(),
                        ACTIVE_ALLOCATION_STATES
                )
                .stream()
                .collect(Collectors.toMap(
                        row -> (Long) row[0],
                        row -> (BigDecimal) row[1],
                        BigDecimal::add
                ));

        requestedByLot.forEach((lotId, requested) -> {
            LotMaster lot = lotsById.get(lotId);
            BigDecimal available = lot != null
                    ? safe(lot.getAvailable()).subtract(
                    heldByLot.getOrDefault(lotId, BigDecimal.ZERO)
            )
                    : BigDecimal.ZERO;

            if (requested.compareTo(available.add(ApplicationConstants.EPSILON)) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .lot_transaction_validate_insufficient_availability
                );
            }
        });
    }

    private void validateClaimReference(
            InvHeader transferHeader,
            LotTransaction source,
            LotTransaction target,
            WmsRequestHeader requestHeader,
            WmsRequestLine requestLine
    ) {
        boolean validRequest = requestHeader != null
                && requestLine != null
                && ApplicationConstants.WmsRequestType.REQ_TRANSFER.getCode()
                .equalsIgnoreCase(requestHeader.getType())
                && Objects.equals(
                requestHeader.getStatus(),
                ApplicationConstants.STATUS_APPROVED
        )
                && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                .equals(requestHeader.getState())
                && Objects.equals(transferHeader.getRefCode(), requestHeader.getCode())
                && Objects.equals(source.getRefHeaderCode(), requestHeader.getCode());
        if (!validRequest || target == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .inv_header_validate_request_claim_not_found
            );
        }

        boolean validSource = Objects.equals(source.getItemId(), requestLine.getItemId())
                && Objects.equals(source.getSiteId(), requestLine.getSiteId())
                && Objects.equals(source.getWarehouseId(), requestLine.getWarehouseId())
                && Objects.equals(source.getLocationId(), requestLine.getLocationId())
                && (requestLine.getLotId() == null
                || Objects.equals(source.getLotId(), requestLine.getLotId()));
        boolean validTarget = Objects.equals(target.getItemId(), requestLine.getItemId())
                && Objects.equals(target.getSiteId(), requestLine.getToSiteId())
                && Objects.equals(target.getWarehouseId(), requestLine.getToWarehouseId())
                && Objects.equals(target.getLocationId(), requestLine.getToLocationId());
        if (!validSource || !validTarget) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .item_warehouse_allocation_validate_invalid_parent
            );
        }

        if (!Objects.equals(source.getUnit(), requestLine.getUnit())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_request_line_validate_not_equals_unit,
                    requestLine.getId()
            );
        }
    }

    private void validateRequestLine(WmsRequestLine line, LotMaster lot) {
        boolean valid = line != null
                && (line.getLotId() == null || lot != null)
                && (lot == null || Objects.equals(line.getItemId(), lot.getItemId()))
                && (lot == null || Objects.equals(line.getSiteId(), lot.getSiteId()))
                && (lot == null || Objects.equals(line.getWarehouseId(), lot.getWarehouseId()))
                && (lot == null || Objects.equals(line.getLocationId(), lot.getLocationId()))
                && (lot == null || Objects.equals(line.getUnit(), lot.getUnit()))
                && line.getReqQuantity() != null
                && line.getReqQuantity().compareTo(ApplicationConstants.EPSILON) >= 0;
        if (!valid) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_transfer_request_validate_source_lot_scope
            );
        }
    }

    private void reserveLine(
            RequestContext context,
            WmsRequestLine line,
            Map<StockDimension, List<ItemWarehouse>> stocksByDimension,
            List<ItemWarehouseAllocation> allocations
    ) {
        BigDecimal remaining = safe(line.getReqQuantity());
        List<ItemWarehouse> candidates = stocksByDimension.getOrDefault(
                StockDimension.of(line),
                List.of()
        );

        for (ItemWarehouse stock : candidates) {
            BigDecimal reserved = safe(stock.getAvailable()).min(remaining);
            if (reserved.signum() <= 0) {
                continue;
            }

            allocations.add(ItemWarehouseAllocation.ofRequestTransfer(
                    context,
                    stock,
                    line,
                    reserved
            ));
            stock.setAllocatedTransfer(
                    safe(stock.getAllocatedTransfer()).add(reserved)
            );
            recompute(stock);
            remaining = remaining.subtract(reserved);

            if (remaining.compareTo(ApplicationConstants.EPSILON) < 0) {
                break;
            }
        }

        if (remaining.compareTo(ApplicationConstants.EPSILON) >= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_request_validate_not_enough_stock,
                    line.getId()
            );
        }
    }

    private void updateRequestProgress(
            RequestContext context,
            List<WmsRequestFulfillment> currentFulfillments
    ) {
        Set<Long> requestHeaderIds = currentFulfillments.stream()
                .map(WmsRequestFulfillment::getRequestHeaderId)
                .collect(Collectors.toSet());
        if (requestHeaderIds.isEmpty()) {
            return;
        }

        List<WmsRequestLine> lines = requestLineRepo
                .findAllByCompanyIdAndHeaderIdIn(
                        context.getCompanyId(),
                        requestHeaderIds
                );
        Set<Long> lineIds = lines.stream()
                .map(WmsRequestLine::getId)
                .collect(Collectors.toSet());
        Map<Long, BigDecimal> transferredByLine;

        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndRequestLineIdIn(
                        context.getCompanyId(),
                        lineIds
                )) {
            transferredByLine = stream
                    .filter(link -> ApplicationConstants.TransactionType.TRANSFER.getValue()
                            .equals(link.getDocumentType()))
                    .filter(link -> ApplicationConstants.WmsFulfillmentState.TRANSFERRED.name()
                            .equals(link.getState()))
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getRequestLineId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    link -> safe(link.getTransferredQuantity()),
                                    BigDecimal::add
                            )
                    ));
        }

        lines.forEach(line -> line.setExecutedQuantity(
                transferredByLine.getOrDefault(line.getId(), BigDecimal.ZERO)
        ));
        requestLineRepo.saveAll(lines);

        Map<Long, BigDecimal> requestedByHeader = lines.stream()
                .collect(Collectors.groupingBy(
                        WmsRequestLine::getHeaderId,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                line -> safe(line.getReqQuantity()),
                                BigDecimal::add
                        )
                ));
        Map<Long, BigDecimal> executedByHeader = lines.stream()
                .collect(Collectors.groupingBy(
                        WmsRequestLine::getHeaderId,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                line -> safe(line.getExecutedQuantity()),
                                BigDecimal::add
                        )
                ));
        Map<Long, WmsRequestHeader> headers = loadRequestHeaders(
                context,
                requestHeaderIds
        );

        headers.values().forEach(header -> {
            BigDecimal requested = requestedByHeader.getOrDefault(
                    header.getId(),
                    BigDecimal.ZERO
            );
            BigDecimal executed = executedByHeader.getOrDefault(
                    header.getId(),
                    BigDecimal.ZERO
            );
            header.setState(executed.compareTo(
                    requested.subtract(ApplicationConstants.EPSILON)
            ) >= 0
                    ? ApplicationConstants.WmsRequestState.COMPLETED.getCode()
                    : ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode());
            touch(context, header);
        });

        requestHeaderRepo.saveAll(headers.values());
    }

    private List<WmsRequestLine> loadRequestLines(
            RequestContext context,
            Long headerId
    ) {
        try (Stream<WmsRequestLine> stream = requestLineRepo
                .streamAllByCompanyIdAndHeaderId(
                        context.getCompanyId(),
                        headerId
                )) {
            return stream.toList();
        }
    }

    private Map<Long, WmsRequestLine> loadRequestLines(
            RequestContext context,
            Set<Long> lineIds
    ) {
        if (lineIds.isEmpty()) {
            return Map.of();
        }
        try (Stream<WmsRequestLine> stream = requestLineRepo
                .streamAllByCompanyIdAndIdIn(context.getCompanyId(), lineIds)) {
            return stream.collect(Collectors.toMap(
                    WmsRequestLine::getId,
                    Function.identity()
            ));
        }
    }

    private Map<Long, WmsRequestHeader> loadRequestHeaders(
            RequestContext context,
            Set<Long> headerIds
    ) {
        if (headerIds.isEmpty()) {
            return Map.of();
        }
        try (Stream<WmsRequestHeader> stream = requestHeaderRepo
                .streamAllByCompanyIdAndIdIn(context.getCompanyId(), headerIds)) {
            return stream.collect(Collectors.toMap(
                    WmsRequestHeader::getId,
                    Function.identity()
            ));
        }
    }

    private List<ItemWarehouseAllocation> loadRequestAllocations(
            RequestContext context,
            Long requestHeaderId
    ) {
        try (Stream<ItemWarehouseAllocation> stream = allocationRepo
                .streamAllByCompanyIdAndTypeAndHeaderIdAndStatus(
                        context.getCompanyId(),
                        ApplicationConstants.AllocationType.REQ_TRANSFER.getValue(),
                        requestHeaderId,
                        ApplicationConstants.STATUS_ACTIVE
                )) {
            return stream
                    .filter(allocation -> ACTIVE_ALLOCATION_STATES.contains(
                            allocation.getState()
                    ))
                    .toList();
        }
    }

    private Map<Long, LotMaster> loadLots(
            RequestContext context,
            Set<Long> lotIds
    ) {
        if (lotIds.isEmpty()) {
            return Map.of();
        }
        try (Stream<LotMaster> stream = lotMasterRepo
                .streamAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            return stream.collect(Collectors.toMap(
                    LotMaster::getId,
                    Function.identity()
            ));
        }
    }

    private List<LotTransaction> loadTransferTransactions(
            RequestContext context,
            Long headerId
    ) {
        try (Stream<LotTransaction> stream = lotTransactionRepo
                .findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
            return stream.toList();
        }
    }

    private List<WmsRequestFulfillment> loadTransferFulfillments(
            RequestContext context,
            Long headerId
    ) {
        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndInvHeaderId(
                        context.getCompanyId(),
                        headerId
                )) {
            return stream
                    .filter(link -> ApplicationConstants.TransactionType.TRANSFER.getValue()
                            .equals(link.getDocumentType()))
                    .toList();
        }
    }

    private Map<Long, ItemWarehouseAllocation> loadAllocations(
            RequestContext context,
            Set<Long> ids
    ) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        try (Stream<ItemWarehouseAllocation> stream = allocationRepo
                .findByCompanyIdAndIdIn(context.getCompanyId(), ids)) {
            return stream.collect(Collectors.toMap(
                    ItemWarehouseAllocation::getId,
                    Function.identity()
            ));
        }
    }

    private Map<Long, ItemWarehouse> loadStocks(
            RequestContext context,
            Set<Long> ids
    ) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        try (Stream<ItemWarehouse> stream = itemWarehouseRepo
                .findByCompanyIdAndIdIn(context.getCompanyId(), ids)) {
            return stream.collect(Collectors.toMap(
                    ItemWarehouse::getId,
                    Function.identity()
            ));
        }
    }

    private void claimParent(
            ItemWarehouseAllocation parent,
            BigDecimal quantity
    ) {
        parent.setRemainingQuantity(
                safe(parent.getRemainingQuantity()).subtract(quantity)
        );
        parent.setExecutedQuantity(
                safe(parent.getExecutedQuantity()).add(quantity)
        );
        updateAllocationState(parent);
    }

    private void updateAllocationState(ItemWarehouseAllocation allocation) {
        BigDecimal remaining = safe(allocation.getRemainingQuantity());
        BigDecimal executed = safe(allocation.getExecutedQuantity());

        if (remaining.compareTo(ApplicationConstants.EPSILON.negate()) < 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .item_warehouse_allocation_validate_not_enough
            );
        }
        if (remaining.compareTo(ApplicationConstants.EPSILON) < 0) {
            allocation.setRemainingQuantity(BigDecimal.ZERO);
            allocation.setState(
                    ApplicationConstants.AllocationState.RELEASED.name()
            );
        } else if (executed.compareTo(ApplicationConstants.EPSILON) < 0) {
            allocation.setState(ApplicationConstants.AllocationState.HOLD.name());
        } else {
            allocation.setState(
                    ApplicationConstants.AllocationState.CONFIRMED.name()
            );
        }
    }

    private boolean isWmsRequestTransfer(InvHeader header) {
        return header != null
                && ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equals(header.getTransaction())
                && ApplicationConstants.InventoryRequestSource.WMS_REQUEST.getCode()
                .equals(header.getRequestSourceType());
    }

    private boolean isSource(LotTransaction transaction) {
        return ApplicationConstants.TransferType.SOURCE.getValue()
                .equalsIgnoreCase(transaction.getRefType());
    }

    private boolean isTarget(LotTransaction transaction) {
        return ApplicationConstants.TransferType.TARGET.getValue()
                .equalsIgnoreCase(transaction.getRefType());
    }

    private boolean isActiveTransferFulfillment(
            WmsRequestFulfillment fulfillment
    ) {
        return ApplicationConstants.TransactionType.TRANSFER.getValue()
                .equals(fulfillment.getDocumentType())
                && Set.of(
                ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                ApplicationConstants.WmsFulfillmentState.TRANSFERRED.name()
        ).contains(fulfillment.getState());
    }

    private void recompute(ItemWarehouse stock) {
        BigDecimal allocated = safe(stock.getAllocatedSo())
                .add(safe(stock.getAllocatedGi()))
                .add(safe(stock.getAllocatedTransfer()));
        stock.setAllocated(allocated);
        stock.setAvailable(safe(stock.getOnHand()).subtract(allocated));
    }

    private void releaseStockHold(ItemWarehouse stock, BigDecimal quantity) {
        BigDecimal allocatedTransfer = safe(stock.getAllocatedTransfer());
        if (allocatedTransfer.add(ApplicationConstants.EPSILON)
                .compareTo(quantity) < 0) {
            // Compatibility for reservations created before allocatedTransfer
            // was introduced; new TRANSFER reservations always use the dedicated
            // bucket above.
            BigDecimal allocatedGi = safe(stock.getAllocatedGi());
            if (allocatedGi.add(ApplicationConstants.EPSILON)
                    .compareTo(quantity) < 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode
                                .item_warehouse_allocation_validate_invalid_parent
                );
            }
            stock.setAllocatedGi(
                    allocatedGi.subtract(quantity).max(BigDecimal.ZERO)
            );
            recompute(stock);
            return;
        }

        stock.setAllocatedTransfer(
                allocatedTransfer.subtract(quantity).max(BigDecimal.ZERO)
        );
        recompute(stock);
    }

    private void touch(
            RequestContext context,
            PersistableEntity<Long> entity
    ) {
        entity.setUpdateBy(context.getRequester());
        entity.setModifiedDate(context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now());
    }

    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private record StockDimension(
            Long itemId,
            Long siteId,
            Long warehouseId,
            Long locationId
    ) {
        private static StockDimension of(ItemWarehouse stock) {
            return new StockDimension(
                    stock.getItemId(),
                    stock.getSiteId(),
                    stock.getWarehouseId(),
                    stock.getLocationId()
            );
        }

        private static StockDimension of(WmsRequestLine line) {
            return new StockDimension(
                    line.getItemId(),
                    line.getSiteId(),
                    line.getWarehouseId(),
                    line.getLocationId()
            );
        }
    }
}
