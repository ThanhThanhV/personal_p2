package com.xdp.inv.wms.operation.service.outbound;

import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/** Quản lý vòng đời fulfillment giữa REQ-GI, Picking task và GI thực tế. */
@Service
@RequiredArgsConstructor
public class WmsPickingFulfillmentService {

    private final WmsRequestFulfillmentRepo fulfillmentRepo;
    private final WmsRequestLineRepo requestLineRepo;
    private final ItemWarehouseAllocationRepo allocationRepo;
    private final WmsTaskLineRepo taskLineRepo;

    public void synchronize(RequestContext context, WmsTask task, List<WmsTaskLine> lines) {
        if (task == null
                || !ApplicationConstants.WmsTaskType.PICKING.getCode().equals(task.getTaskType())
                || CollectionUtils.isEmpty(lines)) {
            return;
        }
        List<WmsTaskLine> requestLines = lines.stream()
                .filter(line -> ApplicationConstants.WmsRefType.REQ_GI.getCode()
                        .equalsIgnoreCase(line.getRefType()))
                .toList();
        if (requestLines.isEmpty()) {
            return;
        }
        if (requestLines.stream().anyMatch(line -> line.getId() == null || line.getRefId() == null)) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                    "REQ_GI_PICKING_REQUIRES_REQUEST_LINE_REFERENCE"
            );
        }

        Set<Long> requestLineIds = requestLines.stream()
                .map(WmsTaskLine::getRefId)
                .collect(Collectors.toSet());
        Map<Long, WmsRequestLine> requestLineById = requestLineRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), requestLineIds)
                .stream()
                .collect(Collectors.toMap(WmsRequestLine::getId, Function.identity()));
        if (requestLineById.size() != requestLineIds.size()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_source
            );
        }

        Set<Long> requestHeaderIds = requestLineById.values().stream()
                .map(WmsRequestLine::getHeaderId)
                .collect(Collectors.toSet());
        List<ItemWarehouseAllocation> availableAllocations;
        try (Stream<ItemWarehouseAllocation> stream = allocationRepo.findData(
                context.getCompanyId(), requestHeaderIds, requestLineIds,
                ApplicationConstants.AllocationType.REQ_GI.getValue(),
                Set.of(ApplicationConstants.AllocationState.CANCELLED.name(),
                        ApplicationConstants.AllocationState.RELEASED.name()))) {
            availableAllocations = stream.toList();
        }
        Map<Long, ItemWarehouseAllocation> allocationById = availableAllocations.stream()
                .collect(Collectors.toMap(ItemWarehouseAllocation::getId, Function.identity()));
        Map<Long, List<ItemWarehouseAllocation>> allocationsByRequestLine = availableAllocations.stream()
                .collect(Collectors.groupingBy(ItemWarehouseAllocation::getTransactionId,
                        LinkedHashMap::new, Collectors.toList()));

        List<WmsTaskLine> normalizedLines = new ArrayList<>();
        for (WmsTaskLine line : requestLines) {
            WmsRequestLine requestLine = requestLineById.get(line.getRefId());
            ItemWarehouseAllocation allocation = line.getRequestAllocationId() != null
                    ? allocationById.get(line.getRequestAllocationId())
                    : allocationsByRequestLine.getOrDefault(line.getRefId(), List.of()).stream()
                    .filter(candidate -> Objects.equals(candidate.getItemId(), line.getItemId()))
                    .filter(candidate -> Objects.equals(candidate.getSiteId(), line.getSiteId()))
                    .filter(candidate -> Objects.equals(candidate.getWarehouseId(), line.getWarehouseId()))
                    .filter(candidate -> safe(candidate.getRemainingQuantity())
                            .compareTo(safe(line.getQuantity())) >= 0)
                    .findFirst().orElse(null);
            if (allocation == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                        line.getRefHeaderCode(), null);
            }
            boolean changed = false;
            if (line.getRequestHeaderId() == null) {
                line.setRequestHeaderId(requestLine.getHeaderId());
                changed = true;
            }
            if (line.getRequestAllocationId() == null) {
                line.setRequestAllocationId(allocation.getId());
                changed = true;
            }
            if (line.getInventoryStockId() == null) {
                line.setInventoryStockId(allocation.getItemWarehouseId());
                changed = true;
            }
            if (line.getInventoryLocationId() == null && allocation.getLocationId() != null) {
                line.setInventoryLocationId(allocation.getLocationId());
                changed = true;
            }
            if (changed) normalizedLines.add(line);
        }
        if (!normalizedLines.isEmpty()) taskLineRepo.saveAll(normalizedLines);

        Map<Long, BigDecimal> otherPickingByAllocation = loadOtherPickingQuantity(
                context, task.getId(), requestLineIds);
        requestLines.stream().collect(Collectors.groupingBy(
                WmsTaskLine::getRequestAllocationId,
                Collectors.reducing(BigDecimal.ZERO, line -> safe(line.getQuantity()), BigDecimal::add)
        )).forEach((allocationId, planned) -> {
            ItemWarehouseAllocation allocation = allocationById.get(allocationId);
            BigDecimal totalPlanned = planned.add(otherPickingByAllocation.getOrDefault(allocationId, BigDecimal.ZERO));
            if (allocation == null || totalPlanned.compareTo(
                    safe(allocation.getRemainingQuantity()).add(ApplicationConstants.EPSILON)) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_fulfillment_validate_exceed_remaining);
            }
        });

        Set<Long> taskLineIds = requestLines.stream().map(WmsTaskLine::getId).collect(Collectors.toSet());
        Map<Long, WmsRequestFulfillment> fulfillmentByTaskLineId;
        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndTaskLineIdIn(context.getCompanyId(), taskLineIds)) {
            fulfillmentByTaskLineId = stream
                    .filter(value -> Objects.equals(ApplicationConstants.STATUS_ACTIVE, value.getStatus()))
                    .filter(value -> ApplicationConstants.WmsTaskType.PICKING.getCode()
                            .equals(value.getDocumentType()))
                    .filter(value -> !ApplicationConstants.WmsFulfillmentState.CANCELLED.name()
                            .equals(value.getState()))
                    .collect(Collectors.toMap(WmsRequestFulfillment::getTaskLineId,
                            Function.identity(), (first, ignored) -> first));
        }

        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";
        List<WmsRequestFulfillment> toSave = new ArrayList<>();
        for (WmsTaskLine line : requestLines) {
            ItemWarehouseAllocation allocation = allocationById.get(line.getRequestAllocationId());
            if (allocation == null
                    || !Objects.equals(allocation.getHeaderId(), line.getRequestHeaderId())
                    || !Objects.equals(allocation.getTransactionId(), line.getRefId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                        line.getRefHeaderCode(), null);
            }
            WmsRequestFulfillment fulfillment = fulfillmentByTaskLineId.get(line.getId());
            if (fulfillment == null) {
                fulfillment = WmsRequestFulfillment.pickingPlanned(
                        context, line.getRequestHeaderId(), line.getRefId(), allocation,
                        task.getId(), line.getId(), line.getQuantity());
            } else {
                boolean sameSource = Objects.equals(fulfillment.getTaskId(), task.getId())
                        && Objects.equals(fulfillment.getRequestHeaderId(), line.getRequestHeaderId())
                        && Objects.equals(fulfillment.getRequestLineId(), line.getRefId())
                        && Objects.equals(fulfillment.getRequestAllocationId(), line.getRequestAllocationId());
                if (!sameSource) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                            line.getId());
                }
                fulfillment.setClaimedQuantity(line.getQuantity());
                fulfillment.setUpdateBy(updater);
                fulfillment.setModifiedDate(now);
            }
            toSave.add(fulfillment);
        }
        fulfillmentRepo.saveAll(toSave);
    }

    /** Tru phan Picking cua phieu khac chua duoc GI claim, cung cong thuc voi generate. */
    private Map<Long, BigDecimal> loadOtherPickingQuantity(
            RequestContext context,
            Long taskId,
            Set<Long> requestLineIds
    ) {
        List<WmsRequestFulfillment> active;
        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo.streamAllByCompanyIdAndRequestLineIdIn(
                context.getCompanyId(), requestLineIds)) {
            active = stream.filter(value -> Objects.equals(ApplicationConstants.STATUS_ACTIVE, value.getStatus()))
                    .filter(value -> !Set.of(ApplicationConstants.WmsFulfillmentState.CANCELLED.name(),
                            ApplicationConstants.WmsFulfillmentState.RELEASED.name()).contains(value.getState()))
                    .toList();
        }
        Map<Long, BigDecimal> picking = new LinkedHashMap<>();
        Map<Long, BigDecimal> giClaims = new LinkedHashMap<>();
        for (WmsRequestFulfillment value : active) {
            if (ApplicationConstants.WmsTaskType.PICKING.getCode().equals(value.getDocumentType())
                    && !Objects.equals(taskId, value.getTaskId())) {
                picking.merge(value.getRequestAllocationId(), safe(value.getClaimedQuantity())
                        .subtract(safe(value.getIssuedQuantity())).max(BigDecimal.ZERO), BigDecimal::add);
            } else if (ApplicationConstants.TransactionType.GI.getValue().equals(value.getDocumentType())
                    && !ApplicationConstants.WmsFulfillmentState.ISSUED.name().equals(value.getState())) {
                giClaims.merge(value.getRequestAllocationId(), safe(value.getClaimedQuantity()), BigDecimal::add);
            }
        }
        picking.replaceAll((allocationId, quantity) -> quantity
                .subtract(giClaims.getOrDefault(allocationId, BigDecimal.ZERO)).max(BigDecimal.ZERO));
        return picking;
    }

    public void cancelUnexecuted(
            RequestContext context,
            List<WmsTaskLine> lines
    ) {
        Set<Long> taskLineIds = lines.stream()
                .filter(line -> ApplicationConstants.WmsRefType.REQ_GI.getCode()
                        .equals(line.getRefType()))
                .map(WmsTaskLine::getId)
                .collect(Collectors.toSet());
        if (taskLineIds.isEmpty()) {
            return;
        }

        List<WmsRequestFulfillment> fulfillments;
        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndTaskLineIdIn(
                        context.getCompanyId(), taskLineIds)) {
            fulfillments = stream
                    .filter(fulfillment -> Set.of(
                            ApplicationConstants.WmsFulfillmentState.PICKING_PLANNED.name(),
                            ApplicationConstants.WmsFulfillmentState.PICKING.name()
                    ).contains(fulfillment.getState()))
                    .toList();
        }

        Instant now = context.getRequestTime() != null
                ? context.getRequestTime()
                : Instant.now();
        fulfillments.forEach(fulfillment -> {
            fulfillment.setState(
                    ApplicationConstants.WmsFulfillmentState.CANCELLED.name());
            fulfillment.setUpdateBy(context.getRequester());
            fulfillment.setModifiedDate(now);
        });
        fulfillmentRepo.saveAll(fulfillments);
    }

    private BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
