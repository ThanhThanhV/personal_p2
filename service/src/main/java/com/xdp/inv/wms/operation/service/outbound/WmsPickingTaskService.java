package com.xdp.inv.wms.operation.service.outbound;

import com.xdp.inv.model.ItemLocation;
import com.xdp.inv.model.ItemWarehouseAllocation;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.model.WarehouseLocation;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.repository.WarehouseLocationRepo;
import com.xdp.inv.service.ItemService;
import com.xdp.inv.service.RedisLockService;
import com.xdp.inv.service.SiteService;
import com.xdp.inv.service.WarehouseLocationService;
import com.xdp.inv.service.WarehouseService;
import com.xdp.inv.wms.operation.dto.WmsPickingPlanLineRequest;
import com.xdp.inv.wms.operation.dto.WmsPickingPlanRequest;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.operation.dto.WmsTaskLineDTO;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class WmsPickingTaskService {

    private final WmsTaskRepo taskRepo;
    private final WmsTaskLineRepo taskLineRepo;
    private final WmsPickingExecutionRepo pickingExecutionRepo;
    private final WmsRequestHeaderRepo requestHeaderRepo;
    private final WmsRequestLineRepo requestLineRepo;
    private final WmsRequestFulfillmentRepo requestFulfillmentRepo;
    private final ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    private final LotMasterRepo lotMasterRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;
    private final ItemService itemService;
    private final SiteService siteService;
    private final WarehouseService warehouseService;
    private final WarehouseLocationService warehouseLocationService;
    private final WmsConfigService wmsConfigService;
    private final RedisLockService redisLockService;
    private final TransactionTemplate transactionTemplate;
    private final WmsPickingStockService stockService;

    public WmsTaskDTO generatePickingTaskFromRequest(
            RequestContext context,
            String requestCode
    ) {
        return generatePickingTaskFromRequest(context, requestCode, null);
    }

    public WmsTaskDTO generatePickingTaskFromRequest(
            RequestContext context,
            String requestCode,
            WmsPickingPlanRequest payload
    ) {
        WmsRequestHeader request = requestHeaderRepo
                .findByCompanyIdAndCode(context.getCompanyId(), requestCode)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_source,
                        ApplicationConstants.WmsRefType.REQ_GI.getCode(),
                        requestCode
                ));
        List<WmsRequestLine> requestLines = requestLineRepo.findByCompanyIdAndHeaderId(
                context.getCompanyId(),
                request.getId()
        );
        Set<String> lockKeys = new LinkedHashSet<>();
        lockKeys.add(RedisLockService.LockKeyBuilder.wmsRequestCode(
                context.getCompanyId(),
                requestCode
        ));
        requestLines.stream()
                .filter(line -> line.getSiteId() != null
                        && line.getWarehouseId() != null
                        && line.getItemId() != null)
                .map(line -> RedisLockService.LockKeyBuilder.wmsPickingPool(
                        context.getCompanyId(),
                        line.getSiteId(),
                        line.getWarehouseId(),
                        line.getItemId()
                ))
                .forEach(lockKeys::add);

        return redisLockService.executeMultiLock(
                new ArrayList<>(lockKeys),
                () -> transactionTemplate.execute(status ->
                        generatePickingTaskFromRequestLocked(context, requestCode, payload)),
                2,
                100
        );
    }

    private WmsTaskDTO generatePickingTaskFromRequestLocked(
            RequestContext context,
            String requestCode,
            WmsPickingPlanRequest payload
    ) {
        validateWmsLogisticsEnabled(context);

        WmsRequestHeader request = requestHeaderRepo
                .findByCompanyIdAndCode(context.getCompanyId(), requestCode)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_source,
                        ApplicationConstants.WmsRefType.REQ_GI.getCode(),
                        requestCode
                ));

        boolean validSource = ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(request.getType())
                && Objects.equals(request.getStatus(), ApplicationConstants.STATUS_APPROVED)
                && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                .equals(request.getState());

        if (!validSource) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                    requestCode,
                    request.getStatus()
            );
        }

        List<WmsTask> relatedTasks = findPickingTasksForGi(context, requestCode);
        Optional<WmsTask> openTask = relatedTasks.stream()
                .filter(this::isOpenTask)
                .findFirst();

        if (openTask.isPresent()) {
            WmsTask task = openTask.get();
            return mapToDTO(
                    context,
                    task,
                    taskLineRepo.findByCompanyIdAndTaskId(context.getCompanyId(), task.getId())
            );
        }

        List<WmsRequestLine> requestLines = requestLineRepo.findByCompanyIdAndHeaderId(
                context.getCompanyId(),
                request.getId()
        );
        if (requestLines.isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_not_exists_source_lines,
                    ApplicationConstants.WmsRefType.REQ_GI.getCode(),
                    requestCode
            );
        }

        Set<Long> itemIds = new HashSet<>();
        Set<Long> requestLineIds = requestLines.stream()
                .peek(line -> { if (line.getItemId() != null) itemIds.add(line.getItemId()); })
                .map(WmsRequestLine::getId)
                .collect(Collectors.toSet());
        itemService.validateActiveItems(context, itemIds);
        List<ItemWarehouseAllocation> allocations;
        try (Stream<ItemWarehouseAllocation> stream = itemWarehouseAllocationRepo.findData(
                context.getCompanyId(),
                Set.of(request.getId()),
                requestLineIds,
                ApplicationConstants.AllocationType.REQ_GI.getValue(),
                Set.of(
                        ApplicationConstants.AllocationState.RELEASED.name(),
                        ApplicationConstants.AllocationState.CANCELLED.name()
                )
        )) {
            allocations = stream
                    .filter(allocation -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE,
                            allocation.getStatus()
                    ))
                    .toList();
        }

        Map<Long, BigDecimal> plannedByAllocation = loadPlannedRequestPickingQuantity(
                context,
                requestLineIds
        );

        String taskCode = buildPickingTaskCode(requestCode, !relatedTasks.isEmpty());
        WmsTask savedTask = taskRepo.save(WmsTask.of(
                context,
                taskCode,
                ApplicationConstants.WmsTaskType.PICKING,
                request.getOrgId(),
                request.getDescription()
        ));

        List<WmsTaskLine> plannedLines = isManualPickingPlan(payload)
                ? buildSelectedRequestPickingPlan(
                        context,
                        savedTask.getId(),
                        requestLines,
                        allocations,
                        plannedByAllocation,
                        payload.getLines()
                )
                : buildRequestPickingPlan(
                        context,
                        savedTask.getId(),
                        requestLines,
                        allocations,
                        plannedByAllocation
                );
        if (plannedLines.isEmpty()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_not_exists_source_lines,
                    ApplicationConstants.WmsRefType.REQ_GI.getCode(),
                    requestCode
            );
        }

        List<WmsTaskLine> savedLines = taskLineRepo.saveAll(plannedLines);
        Map<Long, ItemWarehouseAllocation> allocationById = allocations.stream()
                .collect(Collectors.toMap(
                        ItemWarehouseAllocation::getId,
                        Function.identity(),
                        (first, ignored) -> first
                ));
        List<WmsRequestFulfillment> fulfillments = savedLines.stream()
                .map(line -> WmsRequestFulfillment.pickingPlanned(
                        context,
                        request.getId(),
                        line.getRefId(),
                        allocationById.get(line.getRequestAllocationId()),
                        savedTask.getId(),
                        line.getId(),
                        line.getQuantity()
                ))
                .toList();
        requestFulfillmentRepo.saveAll(fulfillments);

        return mapToDTO(context, savedTask, savedLines);
    }

    private Map<Long, BigDecimal> loadPlannedRequestPickingQuantity(
            RequestContext context,
            Set<Long> requestLineIds
    ) {
        try (Stream<WmsRequestFulfillment> stream = requestFulfillmentRepo
                .streamAllByCompanyIdAndRequestLineIdIn(
                        context.getCompanyId(),
                        requestLineIds
                )) {
            List<WmsRequestFulfillment> fulfillments = stream
                    .filter(fulfillment -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE,
                            fulfillment.getStatus()
                    ))
                    .filter(fulfillment -> !Set.of(
                            ApplicationConstants.WmsFulfillmentState.CANCELLED.name(),
                            ApplicationConstants.WmsFulfillmentState.RELEASED.name()
                    ).contains(fulfillment.getState()))
                    .toList();

            Map<Long, BigDecimal> pickingPlan = fulfillments.stream()
                    .filter(fulfillment -> ApplicationConstants.WmsTaskType.PICKING.getCode()
                            .equals(fulfillment.getDocumentType()))
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getRequestAllocationId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    fulfillment -> safe(fulfillment.getClaimedQuantity())
                                            .subtract(safe(fulfillment.getIssuedQuantity()))
                                            .max(BigDecimal.ZERO),
                                    BigDecimal::add
                            )
                    ));
            Map<Long, BigDecimal> openGiClaim = fulfillments.stream()
                    .filter(fulfillment -> ApplicationConstants.TransactionType.GI.getValue()
                            .equals(fulfillment.getDocumentType()))
                    .filter(fulfillment -> !ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                            .equals(fulfillment.getState()))
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getRequestAllocationId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    fulfillment -> safe(fulfillment.getClaimedQuantity()),
                                    BigDecimal::add
                            )
                    ));

            return pickingPlan.entrySet().stream().collect(Collectors.toMap(
                    Map.Entry::getKey,
                    entry -> entry.getValue()
                            .subtract(openGiClaim.getOrDefault(
                                    entry.getKey(),
                                    BigDecimal.ZERO
                            ))
                            .max(BigDecimal.ZERO)
            ));
        }
    }

    /**
     * Giữ fulfillment của Picking nguồn REQ-GI khớp với các dòng task nháp sau khi tạo/sửa.
     * Fulfillment là dữ liệu bắt buộc được kiểm tra lại khi gửi duyệt và khi callback phê duyệt.
     */
    private boolean isManualPickingPlan(WmsPickingPlanRequest payload) {
        return payload != null && !CollectionUtils.isEmpty(payload.getLines());
    }

    /**
     * Lập Picking theo đúng các vị trí FE đã chọn từ {@code locationOptions}.
     * FE chỉ gửi dòng yêu cầu, vị trí, lô và số lượng; các khóa allocation/tồn chính thức
     * luôn được backend tự ánh xạ để không thể lấy nhầm reservation của yêu cầu khác.
     */
    private List<WmsTaskLine> buildSelectedRequestPickingPlan(
            RequestContext context,
            Long taskId,
            List<WmsRequestLine> requestLines,
            List<ItemWarehouseAllocation> allocations,
            Map<Long, BigDecimal> plannedByAllocation,
            List<WmsPickingPlanLineRequest> selections
    ) {
        Map<Long, WmsRequestLine> lineById = requestLines.stream()
                .collect(Collectors.toMap(WmsRequestLine::getId, Function.identity()));
        Map<Long, List<ItemWarehouseAllocation>> allocationsByLine = allocations.stream()
                .filter(allocation -> lineById.containsKey(allocation.getTransactionId()))
                .collect(Collectors.groupingBy(
                        ItemWarehouseAllocation::getTransactionId,
                        LinkedHashMap::new,
                        Collectors.toList()
                ));
        Set<String> selectedLocationCodes = selections.stream()
                .filter(Objects::nonNull)
                .map(WmsPickingPlanLineRequest::getFromLocationCode)
                .filter(code -> !StringUtils.isBlank(code))
                .collect(Collectors.toSet());
        Map<String, WarehouseLocation> selectedLocationByCode;
        try (Stream<WarehouseLocation> stream = selectedLocationCodes.isEmpty()
                ? Stream.empty()
                : warehouseLocationRepo.findByCompanyIdAndCodeIn(
                        context.getCompanyId(),
                        selectedLocationCodes
                )) {
            selectedLocationByCode = stream.collect(Collectors.toMap(
                    WarehouseLocation::getCode,
                    Function.identity(),
                    (first, ignored) -> first
            ));
        }
        Map<Long, BigDecimal> remainingByAllocation = allocations.stream()
                .collect(Collectors.toMap(
                        ItemWarehouseAllocation::getId,
                        allocation -> safe(allocation.getRemainingQuantity())
                                .subtract(plannedByAllocation.getOrDefault(
                                        allocation.getId(),
                                        BigDecimal.ZERO
                                ))
                                .max(BigDecimal.ZERO)
                ));

        Set<Long> siteIds = requestLines.stream()
                .map(WmsRequestLine::getSiteId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> warehouseIds = requestLines.stream()
                .map(WmsRequestLine::getWarehouseId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> itemIds = requestLines.stream()
                .map(WmsRequestLine::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        WmsPickingStockService.Snapshot snapshot = stockService.load(context, siteIds, warehouseIds, itemIds, Set.of());

        List<WmsTaskLine> result = new ArrayList<>();
        for (WmsPickingPlanLineRequest selection : selections) {
            validatePickingSelection(selection);

            WmsRequestLine requestLine = lineById.get(selection.getRequestLineId());
            if (requestLine == null) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_found_source,
                        selection.getRequestLineId()
                );
            }
            resolvePickingSelectionLocation(
                    selection,
                    requestLine,
                    selectedLocationByCode
            );
            if (requestLine.getLotId() != null
                    && !Objects.equals(requestLine.getLotId(), selection.getLotId())) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id
                );
            }

            WmsPickingStockService.Candidate candidate = snapshot.candidates().stream()
                    .filter(c -> c.matches(
                            requestLine.getSiteId(), requestLine.getWarehouseId(), requestLine.getItemId(),
                            requestLine.getLocationId(), selection.getLotId()))
                    .filter(c -> Objects.equals(c.key().locationId(), selection.getFromLocationId()))
                    .filter(c -> selection.getStockSource() == null
                            || Objects.equals(c.key().source(), selection.getStockSource()))
                    .filter(c -> snapshot.available(c).compareTo(selection.getQuantity()) >= 0)
                    .findFirst()
                    .orElseThrow(() -> new BusinessException(
                            ApplicationConstants.ValidationCode.lot_master_validate_not_enough_quantity));
            ItemLocation physicalStock = candidate.stock();
            BigDecimal quantityToAllocate = selection.getQuantity();
            for (ItemWarehouseAllocation allocation : allocationsByLine.getOrDefault(
                    requestLine.getId(),
                    List.of()
            )) {
                BigDecimal allocationAvailable = remainingByAllocation.getOrDefault(
                        allocation.getId(),
                        BigDecimal.ZERO
                );
                if (allocationAvailable.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    continue;
                }

                BigDecimal planned = quantityToAllocate.min(allocationAvailable);
                WmsTaskLine plannedLine = WmsTaskLine.requestPickingPlan(
                        context,
                        taskId,
                        requestLine,
                        allocation,
                        physicalStock,
                        planned
                );
                plannedLine.setStockSource(candidate.key().source());
                result.add(plannedLine);
                remainingByAllocation.put(
                        allocation.getId(),
                        allocationAvailable.subtract(planned)
                );
                quantityToAllocate = quantityToAllocate.subtract(planned);

                if (quantityToAllocate.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    break;
                }
            }

            if (quantityToAllocate.compareTo(ApplicationConstants.EPSILON) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_invalid_remaining_quantity
                );
            }
            snapshot.take(candidate, selection.getQuantity());
        }
        return result;
    }

    private void validatePickingSelection(WmsPickingPlanLineRequest selection) {
        if (selection == null || selection.getRequestLineId() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_ref_id
            );
        }
        PickingStockSource.normalize(selection.getStockSource());
        if (selection.getFromLocationId() == null
                && StringUtils.isBlank(selection.getFromLocationCode())
                && !PickingStockSource.isOfficial(selection.getStockSource())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_blank_from_location_id
            );
        }
        if (selection.getLotId() == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_not_equals_lot_id
            );
        }
        if (selection.getQuantity() == null
                || selection.getQuantity().compareTo(ApplicationConstants.EPSILON) <= 0) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_line_validate_invalid_quantity
            );
        }
    }

    public void resolvePickingSelectionLocation(
            WmsPickingPlanLineRequest selection,
            WmsRequestLine requestLine,
            Map<String, WarehouseLocation> locationByCode
    ) {
        if (StringUtils.isBlank(selection.getFromLocationCode())) {
            return;
        }
        WarehouseLocation location = locationByCode.get(selection.getFromLocationCode());
        if (location == null) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.warehouse_location_validate_not_found
            );
        }
        if (selection.getFromLocationId() != null
                && !Objects.equals(selection.getFromLocationId(), location.getId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .wms_task_line_validate_not_equals_location_id
            );
        }
        if (requestLine.getWarehouseId() != null
                && location.getWarehouseId() != null
                && !Objects.equals(requestLine.getWarehouseId(), location.getWarehouseId())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .warehouse_location_validate_not_belong_warehouse
            );
        }
        selection.setFromLocationId(location.getId());
    }

    private List<WmsTaskLine> buildRequestPickingPlan(
            RequestContext context,
            Long taskId,
            List<WmsRequestLine> requestLines,
            List<ItemWarehouseAllocation> allocations,
            Map<Long, BigDecimal> plannedByAllocation
    ) {
        Map<Long, WmsRequestLine> lineById = requestLines.stream()
                .collect(Collectors.toMap(WmsRequestLine::getId, Function.identity()));
        List<ItemWarehouseAllocation> availableAllocations = allocations.stream()
                .filter(allocation -> lineById.containsKey(allocation.getTransactionId()))
                .filter(allocation -> safe(allocation.getRemainingQuantity())
                        .subtract(plannedByAllocation.getOrDefault(
                                allocation.getId(),
                                BigDecimal.ZERO
                        )).compareTo(ApplicationConstants.EPSILON) > 0)
                // Uu tien reservation cua dong dich danh, tranh dong AUTO dung het lo da chi dinh.
                .sorted(Comparator.comparing(allocation ->
                        lineById.get(allocation.getTransactionId()).getLotId() == null))
                .toList();

        Set<Long> siteIds = availableAllocations.stream()
                .map(ItemWarehouseAllocation::getSiteId)
                .collect(Collectors.toSet());
        Set<Long> warehouseIds = availableAllocations.stream()
                .map(ItemWarehouseAllocation::getWarehouseId)
                .collect(Collectors.toSet());
        Set<Long> itemIds = availableAllocations.stream()
                .map(ItemWarehouseAllocation::getItemId)
                .collect(Collectors.toSet());

        if (siteIds.isEmpty() || warehouseIds.isEmpty() || itemIds.isEmpty()) {
            return List.of();
        }

        WmsPickingStockService.Snapshot snapshot = stockService.load(context, siteIds, warehouseIds, itemIds, Set.of());
        List<WmsTaskLine> result = new ArrayList<>();

        for (ItemWarehouseAllocation allocation : availableAllocations) {
            WmsRequestLine requestLine = lineById.get(allocation.getTransactionId());
            BigDecimal remaining = safe(allocation.getRemainingQuantity())
                    .subtract(plannedByAllocation.getOrDefault(
                            allocation.getId(),
                            BigDecimal.ZERO
                    ));

            for (WmsPickingStockService.Candidate candidate : snapshot.candidates()) {
                if (!candidate.matches(
                        allocation.getSiteId(), allocation.getWarehouseId(), allocation.getItemId(),
                        allocation.getLocationId(), requestLine.getLotId())) {
                    continue;
                }
                BigDecimal available = snapshot.available(candidate);
                if (available.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    continue;
                }
                BigDecimal planned = remaining.min(available);
                WmsTaskLine plannedLine = WmsTaskLine.requestPickingPlan(
                        context, taskId, requestLine, allocation, candidate.stock(), planned);
                plannedLine.setStockSource(candidate.key().source());
                result.add(plannedLine);
                snapshot.take(candidate, planned);
                remaining = remaining.subtract(planned);
                if (remaining.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    break;
                }
            }

            if (remaining.compareTo(ApplicationConstants.EPSILON) > 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand
                );
            }
        }

        return result;
    }

    /**
     * TRANSFER task di chuyển tồn vị trí trước khi Core posting.
     *
     * <p>Vì vậy cả hai vị trí lá và lô đích phải được xác định từ lúc tạo task.
     * Không cho ghi tạm {@code lotId=0/null}, tránh Core sinh một lô đích khác
     * khi posting và làm lệch {@code item_location}.</p>
     */

    private WmsTaskDTO mapToDTO(RequestContext context, WmsTask task, List<WmsTaskLine> details) {
        WmsTaskDTO dto = mapToDTO(task, details, loadTaskReadReferences(context, details));
        enrichRequestPickingIssueQuantity(context, details, dto);
        return dto;
    }

    private void enrichRequestPickingIssueQuantity(
            RequestContext context,
            List<WmsTaskLine> details,
            WmsTaskDTO dto
    ) {
        Set<Long> requestPickingLineIds = details.stream()
                .filter(line -> ApplicationConstants.WmsRefType.REQ_GI.getCode()
                        .equals(line.getRefType()))
                .map(WmsTaskLine::getId)
                .collect(Collectors.toSet());
        if (requestPickingLineIds.isEmpty() || dto.getLines() == null) {
            return;
        }

        Map<Long, WmsRequestFulfillment> fulfillmentByTaskLine;
        try (Stream<WmsRequestFulfillment> stream = requestFulfillmentRepo
                .streamAllByCompanyIdAndTaskLineIdIn(
                        context.getCompanyId(),
                        requestPickingLineIds
                )) {
            fulfillmentByTaskLine = stream
                    .filter(fulfillment -> ApplicationConstants.WmsTaskType.PICKING.getCode()
                            .equals(fulfillment.getDocumentType()))
                    .filter(fulfillment -> !ApplicationConstants.WmsFulfillmentState.CANCELLED.name()
                            .equals(fulfillment.getState()))
                    .collect(Collectors.toMap(
                            WmsRequestFulfillment::getTaskLineId,
                            Function.identity(),
                            (first, ignored) -> first
                    ));
        }
        dto.getLines().forEach(line -> {
            WmsRequestFulfillment fulfillment = fulfillmentByTaskLine.get(line.getId());
            BigDecimal picked = fulfillment != null
                    ? safe(fulfillment.getPickedQuantity())
                    : BigDecimal.ZERO;
            BigDecimal issued = fulfillment != null
                    ? safe(fulfillment.getIssuedQuantity())
                    : BigDecimal.ZERO;
            line.setIssuedQuantity(issued);
            line.setAvailableToIssue(picked.subtract(issued).max(BigDecimal.ZERO));
        });
    }

    private TaskReadReferences loadTaskReadReferences(RequestContext context, List<WmsTaskLine> details) {
        Set<Long> itemIds = details.stream().map(WmsTaskLine::getItemId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> siteIds = details.stream()
                .flatMap(line -> Stream.of(line.getSiteId(), line.getToSiteId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> warehouseIds = details.stream()
                .flatMap(line -> Stream.of(
                        line.getWarehouseId(),
                        line.getToWarehouseId()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> locationIds = details.stream()
                .flatMap(line -> Stream.of(
                        line.getFromLocationId(),
                        line.getToLocationId(),
                        line.getInventoryLocationId()
                ))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> lotIds = details.stream()
                .flatMap(line -> Stream.of(line.getLotId(), line.getToLotId()))
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ItemDTO> items = itemIds.isEmpty() ? Map.of() : itemService.findMapByIds(context, itemIds);
        Map<Long, SiteDTO> sites = siteIds.isEmpty() ? Map.of() : siteService.findMapByIds(context, siteIds);
        Map<Long, WarehouseDTO> warehouses = warehouseIds.isEmpty()
                ? Map.of()
                : warehouseService.findMapByIds(context, warehouseIds);
        Map<Long, WarehouseLocationDTO> locations = locationIds.isEmpty()
                ? Map.of()
                : warehouseLocationService.findMapByIds(context, locationIds);
        Map<Long, LotMaster> lots;
        try (Stream<LotMaster> stream = lotIds.isEmpty()
                ? Stream.empty()
                : lotMasterRepo.streamAllByCompanyIdAndIdIn(context.getCompanyId(), lotIds)) {
            lots = stream.collect(Collectors.toMap(
                    LotMaster::getId,
                    Function.identity(),
                    (left, right) -> left
            ));
        }

        return new TaskReadReferences(items, sites, warehouses, locations, lots);
    }

    private WmsTaskDTO mapToDTO(WmsTask task, List<WmsTaskLine> details, TaskReadReferences references) {
        List<WmsTaskLineDTO> detailDTOs = details.stream().map(d -> {
            ItemDTO item = getReadReference(references.items(), d.getItemId());
            SiteDTO site = getReadReference(references.sites(), d.getSiteId());
            SiteDTO toSite = getReadReference(references.sites(), d.getToSiteId());
            WarehouseDTO warehouse = getReadReference(references.warehouses(), d.getWarehouseId());
            WarehouseDTO toWarehouse = getReadReference(
                    references.warehouses(),
                    d.getToWarehouseId()
            );
            LotMaster lot = getReadReference(references.lots(), d.getLotId());
            LotMaster toLot = getReadReference(references.lots(), d.getToLotId());
            WarehouseLocationDTO fromLocation = getReadReference(references.locations(), d.getFromLocationId());
            WarehouseLocationDTO toLocation = getReadReference(references.locations(), d.getToLocationId());

            WmsTaskLineDTO dto = d.toDTO(
                    item,
                    site,
                    warehouse,
                    lot,
                    fromLocation,
                    toLocation,
                    toSite,
                    toWarehouse,
                    toLot
            );
            WarehouseLocationDTO inventoryLocation = getReadReference(
                    references.locations(),
                    d.getInventoryLocationId()
            );
            dto.setInventoryLocationCode(
                    inventoryLocation != null ? inventoryLocation.getCode() : null
            );
            dto.setInventoryLocationName(
                    inventoryLocation != null ? inventoryLocation.getName() : null
            );
            return dto;
        }).collect(Collectors.toList());

        return task.toDTO(detailDTOs);
    }

    private record TaskReadReferences(
            Map<Long, ItemDTO> items,
            Map<Long, SiteDTO> sites,
            Map<Long, WarehouseDTO> warehouses,
            Map<Long, WarehouseLocationDTO> locations,
            Map<Long, LotMaster> lots
    ) {
        private static TaskReadReferences empty() {
            return new TaskReadReferences(Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
        }
    }

    private static <T> T getReadReference(Map<Long, T> references, Long id) {
        return id != null ? references.get(id) : null;
    }


    private List<WmsTask> findPickingTasksForGi(
            RequestContext context,
            String giCode
    ) {
        List<WmsTask> tasks;
        try (Stream<WmsTask> stream = taskRepo.streamAllByReference(
                context.getCompanyId(),
                ApplicationConstants.WmsTaskType.PICKING.getCode(),
                giCode
        )) {
            tasks = stream.toList();
        }

        if (!CollectionUtils.isEmpty(tasks)) {
            return tasks;
        }

        String originalCode = ApplicationConstants.WmsTaskType.PICKING.getPrefix() + giCode;
        return taskRepo.findByCompanyIdAndCode(context.getCompanyId(), originalCode)
                .map(List::of)
                .orElseGet(List::of);
    }


    private boolean isActiveTask(WmsTask task) {
        return task != null
                && !ApplicationConstants.STATUS_REJECTED.equals(task.getStatus())
                && !ApplicationConstants.STATUS_CANCELLED.equals(task.getStatus())
                && !ApplicationConstants.WmsTaskState.CANCELLED.getCode()
                .equals(task.getState());
    }

    private boolean isOpenTask(WmsTask task) {
        return isActiveTask(task)
                && Set.of(
                ApplicationConstants.WmsTaskState.NEW.getCode(),
                ApplicationConstants.WmsTaskState.IN_PROGRESS.getCode()
        ).contains(task.getState());
    }

    private String buildPickingTaskCode(String giCode, boolean retry) {
        String baseCode = ApplicationConstants.WmsTaskType.PICKING.getPrefix() + giCode;

        if (!retry) {
            return baseCode;
        }

        String suffix = "-R" + SnowflakeId.getInstance().nextId();
        int maxBaseLength = Math.max(0, 50 - suffix.length());
        return baseCode.substring(0, Math.min(baseCode.length(), maxBaseLength)) + suffix;
    }


    private void validateWmsLogisticsEnabled(RequestContext context) {
        TenantWmsConfig config = wmsConfigService.getWmsConfig(context);
        if (config == null || !config.isEnableWarehouseLogistics()) {
            throw new BusinessException(ApplicationConstants.ValidationCode.wms_config_validate_not_equals_enable_warehouse_logistics);
        }
    }


    private BigDecimal safe(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

}
