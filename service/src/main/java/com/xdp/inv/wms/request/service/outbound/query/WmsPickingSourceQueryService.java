package com.xdp.inv.wms.request.service.outbound.query;

import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.wms.operation.service.outbound.WmsPickingAvailabilityService;
import com.xdp.inv.wms.request.dto.WmsPickingReferenceLineDTO;
import com.xdp.inv.wms.request.dto.WmsRequestHeaderRefDTO;
import com.xdp.inv.wms.request.dto.WmsRequestLineRefDTO;
import com.xdp.inv.wms.request.dto.WmsRequestSearch;
import com.xdp.inv.wms.request.dto.projection.WmsRequestLineRefProjection;
import com.xdp.inv.wms.request.mapper.WmsPickingReferenceMapper;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Read model for REQ-GI sources that can still be planned into Picking tasks. */
@Service
@RequiredArgsConstructor
public class WmsPickingSourceQueryService {

    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestLineRepo requestLineRepo;
    private final ItemWarehouseAllocationRepo allocationRepo;
    private final WmsRequestFulfillmentRepo fulfillmentRepo;
    private final WmsPickingAvailabilityService pickingAvailabilityService;
    private final WmsPickingReferenceMapper pickingReferenceMapper;

    @Transactional(readOnly = true)
    public Page<WmsRequestHeaderRefDTO> search(
            RequestContext context,
            WmsRequestSearch search,
            Pageable pageable
    ) {
        WmsRequestSearch criteria = search != null ? search : new WmsRequestSearch();
        Set<String> activeAllocationStates = Set.of(
                ApplicationConstants.AllocationState.HOLD.name(),
                ApplicationConstants.AllocationState.CONFIRMED.name()
        );
        Page<WmsRequestHeader> page = requestHeaderRepo.searchAvailableForPicking(
                context.getCompanyId(), criteria.getSafeKeyword(),
                ApplicationConstants.WmsRequestType.REQ_GI.getCode(),
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode(),
                ApplicationConstants.AllocationType.REQ_GI.getValue(),
                activeAllocationStates, ApplicationConstants.EPSILON, pageable
        );
        Set<Long> headerIds = page.getContent().stream()
                .map(WmsRequestHeader::getId).collect(Collectors.toSet());
        List<WmsRequestLine> lines = headerIds.isEmpty() ? List.of()
                : requestLineRepo.findAllByCompanyIdAndHeaderIdIn(
                        context.getCompanyId(), headerIds);
        Map<Long, List<WmsRequestLine>> linesByHeader = lines.stream()
                .collect(Collectors.groupingBy(WmsRequestLine::getHeaderId));
        Map<Long, LineQuantity> quantityByLine = buildQuantityByLine(context, lines);

        List<WmsRequestHeaderRefDTO> content = page.getContent().stream()
                .map(header -> summarize(header,
                        linesByHeader.getOrDefault(header.getId(), List.of()),
                        quantityByLine))
                .filter(dto -> dto.getRemainingToPlan() != null
                        && dto.getRemainingToPlan() > ApplicationConstants.EPSILON.doubleValue())
                .toList();
        long totalElements = Math.max(0, page.getTotalElements() - (page.getContent().size() - content.size()));
        return new PageImpl<>(content, pageable, totalElements);
    }

    @Transactional(readOnly = true)
    public List<WmsRequestLineRefDTO> getRequestLines(
            RequestContext context,
            Long requestId
    ) {
        WmsRequestHeader header = requireAvailableHeader(context, requestId);
        List<WmsRequestLine> lines = requestLineRepo.findByCompanyIdAndHeaderId(
                context.getCompanyId(), requestId);
        Map<Long, LineQuantity> quantityByLine = buildQuantityByLine(context, lines);
        Map<Long, WmsRequestLineRefDTO> dtoByLine = requestLineRepo
                .findReferenceLines(context.getCompanyId(), header.getId()).stream()
                .map(line -> WmsRequestLineRefDTO.fromProjection(
                        line, available(line).doubleValue()))
                .collect(Collectors.toMap(WmsRequestLineRefDTO::getId, Function.identity()));

        List<WmsRequestLineRefDTO> result = lines.stream()
                .map(line -> applyAvailability(dtoByLine.get(line.getId()),
                        quantityByLine.getOrDefault(line.getId(), LineQuantity.empty())))
                .filter(Objects::nonNull)
                .filter(dto -> dto.getRemainingToPlan() > ApplicationConstants.EPSILON.doubleValue())
                .toList();
        pickingAvailabilityService.applyLocationOptions(context, result);
        return result;
    }

    @Transactional(readOnly = true)
    public List<WmsPickingReferenceLineDTO> getLocationLines(
            RequestContext context,
            Long requestId
    ) {
        WmsRequestHeader header = requireAvailableHeader(context, requestId);
        return pickingReferenceMapper.expand(header, getRequestLines(context, requestId));
    }

    private Map<Long, LineQuantity> buildQuantityByLine(
            RequestContext context,
            List<WmsRequestLine> lines
    ) {
        Set<Long> lineIds = lines.stream().map(WmsRequestLine::getId).collect(Collectors.toSet());
        if (lineIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, List<ItemWarehouseAllocation>> allocationsByLine;
        try (Stream<ItemWarehouseAllocation> stream = allocationRepo.findData(
                context.getCompanyId(), Set.of(-1L), lineIds,
                ApplicationConstants.AllocationType.REQ_GI.getValue(),
                Set.of(ApplicationConstants.AllocationState.CANCELLED.name(),
                        ApplicationConstants.AllocationState.RELEASED.name()))) {
            allocationsByLine = stream.collect(Collectors.groupingBy(
                    ItemWarehouseAllocation::getTransactionId));
        }
        Map<Long, List<WmsRequestFulfillment>> fulfillmentByLine;
        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndRequestLineIdIn(context.getCompanyId(), lineIds)) {
            fulfillmentByLine = stream.collect(Collectors.groupingBy(
                    WmsRequestFulfillment::getRequestLineId));
        }
        Map<Long, LineQuantity> result = new HashMap<>();
        for (WmsRequestLine line : lines) {
            List<ItemWarehouseAllocation> allocations = allocationsByLine
                    .getOrDefault(line.getId(), List.of()).stream()
                    .filter(a -> Objects.equals(ApplicationConstants.STATUS_ACTIVE, a.getStatus()))
                    .filter(a -> Set.of(ApplicationConstants.AllocationState.HOLD.name(),
                            ApplicationConstants.AllocationState.CONFIRMED.name()).contains(a.getState()))
                    .toList();
            List<WmsRequestFulfillment> fulfillments = fulfillmentByLine
                    .getOrDefault(line.getId(), List.of());
            BigDecimal remainingAllocation = allocations.stream()
                    .map(ItemWarehouseAllocation::getRemainingQuantity).map(this::safe)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal claimed = sum(fulfillments, ApplicationConstants.TransactionType.GI.getValue(),
                    WmsRequestFulfillment::getClaimedQuantity, false);
            BigDecimal issued = fulfillments.stream()
                    .filter(f -> ApplicationConstants.WmsFulfillmentState.ISSUED.name().equals(f.getState()))
                    .filter(f -> ApplicationConstants.TransactionType.GI.getValue().equals(f.getDocumentType()))
                    .map(WmsRequestFulfillment::getIssuedQuantity).map(this::safe)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal picked = sum(fulfillments, ApplicationConstants.WmsTaskType.PICKING.getCode(),
                    WmsRequestFulfillment::getPickedQuantity, false);
            BigDecimal planned = fulfillments.stream().filter(this::isActive)
                    .filter(f -> ApplicationConstants.WmsTaskType.PICKING.getCode().equals(f.getDocumentType()))
                    .map(f -> safe(f.getClaimedQuantity()).subtract(safe(f.getIssuedQuantity())).max(BigDecimal.ZERO))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal openGiClaim = fulfillments.stream().filter(this::isActive)
                    .filter(f -> ApplicationConstants.TransactionType.GI.getValue().equals(f.getDocumentType()))
                    .filter(f -> !ApplicationConstants.WmsFulfillmentState.ISSUED.name().equals(f.getState()))
                    .map(WmsRequestFulfillment::getClaimedQuantity).map(this::safe)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal remainingToPlan = remainingAllocation
                    .subtract(planned.subtract(openGiClaim).max(BigDecimal.ZERO)).max(BigDecimal.ZERO);
            result.put(line.getId(), new LineQuantity(planned, claimed, picked, issued,
                    remainingToPlan, allocations.stream().map(ItemWarehouseAllocation::getId).toList()));
        }
        return result;
    }

    private BigDecimal sum(List<WmsRequestFulfillment> values, String type,
                           Function<WmsRequestFulfillment, BigDecimal> quantity,
                           boolean includeIssuedOnly) {
        return values.stream().filter(this::isActive)
                .filter(f -> type.equals(f.getDocumentType()))
                .filter(f -> !includeIssuedOnly || ApplicationConstants.WmsFulfillmentState.ISSUED.name().equals(f.getState()))
                .map(quantity).map(this::safe).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private WmsRequestHeaderRefDTO summarize(WmsRequestHeader header,
            List<WmsRequestLine> lines, Map<Long, LineQuantity> quantities) {
        BigDecimal requested = BigDecimal.ZERO, planned = BigDecimal.ZERO;
        BigDecimal picked = BigDecimal.ZERO, remaining = BigDecimal.ZERO;
        int availableLines = 0;
        for (WmsRequestLine line : lines) {
            LineQuantity quantity = quantities.getOrDefault(line.getId(), LineQuantity.empty());
            requested = requested.add(safe(line.getReqQuantity()));
            planned = planned.add(quantity.planned());
            picked = picked.add(quantity.picked());
            remaining = remaining.add(quantity.remainingToPlan());
            if (quantity.remainingToPlan().compareTo(ApplicationConstants.EPSILON) > 0) availableLines++;
        }
        return WmsRequestHeaderRefDTO.picking(header, availableLines, requested.doubleValue(),
                planned.doubleValue(), picked.doubleValue(), remaining.doubleValue());
    }

    private WmsRequestLineRefDTO applyAvailability(WmsRequestLineRefDTO dto, LineQuantity quantity) {
        if (dto == null) return null;
        dto.setPlannedQuantity(quantity.planned().doubleValue());
        dto.setPickedQuantity(quantity.picked().doubleValue());
        dto.setIssuedQuantity(quantity.issued().doubleValue());
        dto.setRemainingToPlan(quantity.remainingToPlan().doubleValue());
        dto.setAvailableQuantity(quantity.remainingToPlan().doubleValue());
        dto.setAllocationIds(quantity.allocationIds());
        return dto;
    }

    private WmsRequestHeader requireAvailableHeader(RequestContext context, Long requestId) {
        WmsRequestHeader header = requestHeaderRepo.findByCompanyIdAndId(
                context.getCompanyId(), requestId).orElseThrow(() -> new BusinessException(
                ApplicationConstants.ValidationCode.wms_request_validate_not_found_data, requestId));
        if (!ApplicationConstants.WmsRequestType.REQ_GI.getCode().equalsIgnoreCase(header.getType())
                || !Objects.equals(header.getStatus(), ApplicationConstants.STATUS_APPROVED)
                || !ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode().equals(header.getState())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                    header.getCode(), header.getStatus());
        }
        return header;
    }

    private BigDecimal available(WmsRequestLineRefProjection line) {
        return safe(line.getReqQuantity()).subtract(safe(line.getExecutedQuantity())).max(BigDecimal.ZERO);
    }

    private boolean isActive(WmsRequestFulfillment fulfillment) {
        return Objects.equals(ApplicationConstants.STATUS_ACTIVE, fulfillment.getStatus())
                && !Set.of(ApplicationConstants.WmsFulfillmentState.CANCELLED.name(),
                ApplicationConstants.WmsFulfillmentState.RELEASED.name()).contains(fulfillment.getState());
    }

    private BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    private record LineQuantity(BigDecimal planned, BigDecimal claimed, BigDecimal picked,
                                BigDecimal issued, BigDecimal remainingToPlan,
                                List<Long> allocationIds) {
        private static LineQuantity empty() {
            return new LineQuantity(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                    BigDecimal.ZERO, BigDecimal.ZERO, List.of());
        }
    }
}
