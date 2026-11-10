package com.xdp.inv.wms.operation.service.query;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.inv.dto.projection.ReferenceQuantityProjection;
import com.xdp.inv.dto.response.TaskCountResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.LotMaster;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.wms.operation.dto.*;
import com.xdp.inv.wms.operation.dto.projection.WmsTaskProjection;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.service.WmsConfigService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.PageImpl;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.CollectionUtils;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class WmsTaskQueryService {

    private final WmsTaskRepo taskRepo;
    private final WmsTaskLineRepo taskLineRepo;
    private final WmsPickingExecutionRepo pickingExecutionRepo;
    private final WmsRequestFulfillmentRepo requestFulfillmentRepo;
    private final InvHeaderRepo invHeaderRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final LotMasterRepo lotMasterRepo;
    private final MdInventoryCatalog mdCatalog;
    private final WmsConfigService wmsConfigService;

    public Page<WmsTaskDTO> searchTasks(RequestContext context, WmsTaskSearch search, Pageable pageable) {
        WmsTaskSearch reqSearch = search != null ? search : new WmsTaskSearch();
        Integer statusWork = reqSearch.getSafeStatusWork();

        Page<WmsTaskProjection> page;
        if (statusWork == -1) {
            page = taskRepo.searchAll(
                    context.getCompanyId(), context.getRequester(), reqSearch.getSafeKeyword(),
                    reqSearch.getTaskTypes(), reqSearch.getStates(), reqSearch.getStatuses(),
                    pageable
            );
        } else {
            page = taskRepo.searchWithTask(
                    context.getCompanyId(), context.getRequester(), reqSearch.getSafeKeyword(),
                    reqSearch.getTaskTypes(), reqSearch.getStates(), reqSearch.getStatuses(),
                    statusWork, pageable
            );
        }

        return page.map(WmsTaskProjection::toDTO);
    }

    @Transactional(readOnly = true)
    public Page<WmsPutAwaySourceHeaderDTO> searchAvailablePutAwaySources(
            RequestContext context,
            WmsTaskSearch search,
            Pageable pageable
    ) {
        WmsTaskSearch criteria = search != null ? search : new WmsTaskSearch();
        Set<Integer> excludedStatuses = Set.of(
                ApplicationConstants.STATUS_REJECTED,
                ApplicationConstants.STATUS_CANCELLED
        );

        Set<Long> candidateItemIds = invHeaderRepo.findPutAwaySourceItemIds(
                context.getCompanyId(), criteria.getSafeKeyword(), ApplicationConstants.TransactionType.GR.getValue(),
                ApplicationConstants.STATUS_APPROVED, excludedStatuses);
        Map<Long, ItemDTO> items = mdCatalog.itemsByIds(context, candidateItemIds);
        Set<Long> stockItemIds = items.values().stream().filter(item -> Boolean.TRUE.equals(item.getStock()))
                .map(ItemDTO::getId).collect(Collectors.toSet());
        if (stockItemIds.isEmpty()) {
            return Page.empty(pageable);
        }

        Page<InvHeader> page = invHeaderRepo.searchAvailablePutAwaySources(
                context.getCompanyId(),
                criteria.getSafeKeyword(),
                ApplicationConstants.TransactionType.GR.getValue(),
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsTaskType.PUT_AWAY.getCode(),
                excludedStatuses,
                excludedStatuses,
                ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                ApplicationConstants.EPSILON,
                stockItemIds,
                pageable
        );

        Set<Long> headerIds = page.getContent().stream()
                .map(InvHeader::getId)
                .collect(Collectors.toSet());

        List<WmsPutAwaySourceLineDTO> sourceLines = loadPutAwaySourceLines(
                context,
                headerIds,
                items
        );
        Map<Long, BigDecimal> allocatedByTransaction = loadAllocatedPutAwayQuantity(
                context,
                sourceLines
        );

        Map<Long, PutAwayHeaderQuantity> quantityByHeader = sourceLines.stream()
                .collect(Collectors.groupingBy(
                        WmsPutAwaySourceLineDTO::getHeaderId,
                        Collectors.collectingAndThen(
                                Collectors.toList(),
                                lines -> summarizePutAwayHeader(lines, allocatedByTransaction)
                        )
                ));

        List<WmsPutAwaySourceHeaderDTO> result = page.getContent().stream()
                .map(header -> {
                    PutAwayHeaderQuantity quantity = quantityByHeader.getOrDefault(
                            header.getId(),
                            PutAwayHeaderQuantity.empty()
                    );

                    return WmsPutAwaySourceHeaderDTO.from(
                            header,
                            quantity.availableLineCount(),
                            quantity.received(),
                            quantity.allocated(),
                            quantity.available()
                    );
                })
                .toList();

        return new PageImpl<>(result, pageable, page.getTotalElements());
    }

    @Transactional(readOnly = true)
    public List<WmsPutAwaySourceLineDTO> getAvailablePutAwaySourceLines(
            RequestContext context,
            Long headerId
    ) {
        InvHeader header = invHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), headerId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_source,
                        ApplicationConstants.TransactionType.GR.getValue(),
                        headerId
                ));

        if (!ApplicationConstants.TransactionType.GR.getValue().equalsIgnoreCase(header.getTransaction())) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_type,
                    header.getCode()
            );
        }
        if (!ApplicationConstants.STATUS_APPROVED.equals(header.getStatus())) {
            return List.of();
        }
        if (invHeaderRepo.existsByCompanyIdAndRefCodeAndRefTypeAndStatusNotIn(
                context.getCompanyId(),
                header.getCode(),
                ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue(),
                Set.of(ApplicationConstants.STATUS_REJECTED, ApplicationConstants.STATUS_CANCELLED)
        )) {
            return List.of();
        }

        List<WmsPutAwaySourceLineDTO> sourceLines = loadPutAwaySourceLines(
                context,
                Set.of(headerId)
        );
        Map<Long, BigDecimal> allocatedByTransaction = loadAllocatedPutAwayQuantity(
                context,
                sourceLines
        );

        return sourceLines.stream()
                .map(line -> toPutAwaySourceLineDTO(line, allocatedByTransaction))
                .filter(dto -> dto.getAvailableQuantity().compareTo(ApplicationConstants.EPSILON) > 0)
                .toList();
    }

    /*@Transactional(readOnly = true)
    public Page<WmsPickingSourceHeaderDTO> searchAvailablePickingSources(
            RequestContext context,
            WmsTaskSearch search,
            Pageable pageable
    ) {
        Set<Integer> excludedStatuses = Set.of(
                ApplicationConstants.STATUS_REJECTED,
                ApplicationConstants.STATUS_CANCELLED
        );
        Page<InvHeader> candidates = invHeaderRepo.searchAvailablePutAwaySources(
                context.getCompanyId(),
                search != null ? search.getSafeKeyword() : "#",
                ApplicationConstants.TransactionType.GI.getValue(),
                ApplicationConstants.STATUS_APPROVED,
                ApplicationConstants.WmsTaskType.PICKING.getCode(),
                excludedStatuses,
                excludedStatuses,
                ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                ApplicationConstants.EPSILON,
                pageable
        );
        List<InvHeader> headers = candidates.getContent().stream()
                .filter(InvHeader::isReleasedGoodsIssue)
                .filter(header -> !header.isWmsRequestSource())
                .toList();
        Set<Long> headerIds = headers.stream().map(InvHeader::getId).collect(Collectors.toSet());
        List<WmsPutAwaySourceLineDTO> sourceLines = loadPutAwaySourceLines(context, headerIds);
        Map<Long, BigDecimal> planned = loadAllocatedPickingQuantity(context, sourceLines);
        Map<Long, BigDecimal> picked = loadPickedQuantity(context, sourceLines);
        Map<Long, List<WmsPutAwaySourceLineDTO>> linesByHeader = sourceLines.stream()
                .collect(Collectors.groupingBy(WmsPutAwaySourceLineDTO::getHeaderId));

        List<WmsPickingSourceHeaderDTO> content = headers.stream()
                .map(header -> summarizePickingHeader(
                        header,
                        linesByHeader.getOrDefault(header.getId(), List.of()),
                        planned,
                        picked
                ))
                .filter(dto -> dto.getRemainingToPlan().compareTo(ApplicationConstants.EPSILON) > 0)
                .toList();
        return new PageImpl<>(content, pageable, content.size());
    }*/

    /*@Transactional(readOnly = true)
    public List<WmsPickingSourceLineDTO> getAvailablePickingSourceLines(
            RequestContext context,
            Long headerId
    ) {
        InvHeader header = invHeaderRepo.findByCompanyIdAndId(context.getCompanyId(), headerId)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_source,
                        ApplicationConstants.WmsRefType.GI.getCode(), headerId));
        if (header.isWmsRequestSource() || !header.isReleasedGoodsIssue()) {
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.wms_task_validate_invalid_source_status,
                    header.getCode(), header.getStatus());
        }
        List<WmsPutAwaySourceLineDTO> sourceLines = loadPutAwaySourceLines(
                context, Set.of(headerId));
        Map<Long, BigDecimal> planned = loadAllocatedPickingQuantity(context, sourceLines);
        Map<Long, BigDecimal> picked = loadPickedQuantity(context, sourceLines);
        return sourceLines.stream()
                .map(line -> WmsPickingSourceLineDTO.from(
                        line,
                        planned.getOrDefault(line.getId(), BigDecimal.ZERO),
                        picked.getOrDefault(line.getId(), BigDecimal.ZERO)
                ))
                .filter(line -> line.getRemainingToPlan().compareTo(ApplicationConstants.EPSILON) > 0)
                .toList();
    }*/

    @Transactional(readOnly = true)
    public TaskCountResponse countTaskSummary(RequestContext context, String taskType) {
        Set<String> taskTypes = StringUtils.isNotEmpty(taskType) ? Set.of(taskType.trim()) : Set.of("#");
        return taskRepo.countTaskSummary(context.getCompanyId(), context.getRequester(), taskTypes);
    }

    @Transactional(readOnly = true)
    public List<WmsTaskDTO> exportTasks(RequestContext context, WmsTaskSearch search) {
        WmsTaskSearch reqSearch = search != null ? search : new WmsTaskSearch();
        Integer statusWork = reqSearch.getSafeStatusWork();

        List<WmsTaskProjection> projections;
        if (statusWork == -1) {
            projections = taskRepo.searchAll(
                    context.getCompanyId(), context.getRequester(), reqSearch.getSafeKeyword(),
                    reqSearch.getTaskTypes(), reqSearch.getStates(), reqSearch.getStatuses()
            );
        } else {
            projections = taskRepo.searchWithTask(
                    context.getCompanyId(), context.getRequester(), reqSearch.getSafeKeyword(),
                    reqSearch.getTaskTypes(), reqSearch.getStates(), reqSearch.getStatuses(),
                    statusWork
            );
        }

        if (CollectionUtils.isEmpty(projections)) {
            return Collections.emptyList();
        }

        return projections.stream().map(WmsTaskProjection::toDTO).collect(Collectors.toList());
    }

    private Page<WmsTaskDTO> mapTasksToDTOPage(RequestContext context, Page<WmsTask> page) {
        if (page.isEmpty()) {
            return page.map(task -> mapToDTO(task, List.of(), TaskReadReferences.empty()));
        }

        Set<Long> taskIds = page.getContent().stream().map(WmsTask::getId).collect(Collectors.toSet());
        List<WmsTaskLine> allLines = taskLineRepo.findByCompanyIdAndTaskIdIn(context.getCompanyId(), taskIds);
        Map<Long, List<WmsTaskLine>> linesByTaskId = allLines.stream()
                .collect(Collectors.groupingBy(WmsTaskLine::getTaskId));
        TaskReadReferences references = loadTaskReadReferences(context, allLines);

        return page.map(task -> mapToDTO(
                task,
                linesByTaskId.getOrDefault(task.getId(), List.of()),
                references
        ));
    }

    @Transactional(readOnly = true)
    public WmsTaskDTO getTaskDetails(RequestContext context, Long id) {
        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));
        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(
                context.getCompanyId(), task.getId());
        return mapToDTO(context, task, details);
    }

    @Transactional(readOnly = true)
    public WmsTaskDTO getTaskHeader(RequestContext context, Long id) {
        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));
        return mapToDTO(task, List.of(), TaskReadReferences.empty());
    }

    @Transactional(readOnly = true)
    public List<WmsTaskLineDTO> getTaskLines(RequestContext context, Long id) {
        WmsTask task = taskRepo.findByCompanyIdAndId(context.getCompanyId(), id)
                .orElseThrow(() -> new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_validate_not_found_id, id));
        List<WmsTaskLine> details = taskLineRepo.findByCompanyIdAndTaskId(
                context.getCompanyId(), task.getId());
        return mapToDTO(context, task, details).getLines();
    }

    public WmsTaskDTO mapToDTO(RequestContext context, WmsTask task, List<WmsTaskLine> details) {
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

        Map<Long, ItemDTO> items = itemIds.isEmpty() ? Map.of() : mdCatalog.itemsByIds(context, itemIds);
        Map<Long, SiteDTO> sites = siteIds.isEmpty() ? Map.of() : mdCatalog.sitesByIds(context, siteIds);
        Map<Long, WarehouseDTO> warehouses = warehouseIds.isEmpty()
                ? Map.of()
                : mdCatalog.warehousesByIds(context, warehouseIds);
        Map<Long, WarehouseLocationDTO> locations = locationIds.isEmpty()
                ? Map.of()
                : mdCatalog.locationsByIds(context, locationIds);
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


    private List<WmsPutAwaySourceLineDTO> loadPutAwaySourceLines(RequestContext context, Set<Long> headerIds) {
        return loadPutAwaySourceLines(context, headerIds, null);
    }

    private List<WmsPutAwaySourceLineDTO> loadPutAwaySourceLines(
            RequestContext context, Set<Long> headerIds, Map<Long, ItemDTO> resolvedItems) {
        if (headerIds.isEmpty()) {
            return List.of();
        }
        List<WmsPutAwaySourceLineDTO> rows;
        try (Stream<WmsPutAwaySourceLineDTO> stream = invTransactionRepo.findPutAwaySourceLinesByHeaderIds(
                context.getCompanyId(), headerIds)) {
            rows = stream.toList();
        }
        Set<Long> itemIds = rows.stream().map(WmsPutAwaySourceLineDTO::getItemId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ItemDTO> items = resolvedItems != null ? resolvedItems : mdCatalog.itemsByIds(context, itemIds);
        List<Object[]> dimensions = new ArrayList<>(rows.size());
        for (WmsPutAwaySourceLineDTO row : rows) {
            dimensions.add(new Object[]{null, row.getSiteId(), row.getWarehouseId(), row.getLocationId()});
        }
        MdInventoryCatalog.CatalogReferences storage = mdCatalog.references(context, dimensions);
        MdInventoryCatalog.CatalogReferences references = new MdInventoryCatalog.CatalogReferences(
                items, storage.getSites(), storage.getWarehouses(), storage.getLocations(), true);
        mdCatalog.enrichWithReferences(context, rows, references);
        return rows.stream().filter(row -> {
            ItemDTO item = row.getItemId() == null ? null : items.get(row.getItemId());
            return item != null && Boolean.TRUE.equals(item.getStock())
                    && row.getSiteId() != null && references.getSites().containsKey(row.getSiteId())
                    && row.getWarehouseId() != null && references.getWarehouses().containsKey(row.getWarehouseId());
        }).toList();
    }

    private Map<Long, BigDecimal> loadAllocatedPutAwayQuantity(
            RequestContext context,
            List<WmsPutAwaySourceLineDTO> sourceLines
    ) {
        Set<Long> transactionIds = sourceLines.stream()
                .map(WmsPutAwaySourceLineDTO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        return loadAllocatedPutAwayQuantityByIds(context, transactionIds);
    }

    private Map<Long, BigDecimal> loadAllocatedPutAwayQuantityByIds(
            RequestContext context,
            Set<Long> transactionIds
    ) {

        if (transactionIds.isEmpty()) {
            return Map.of();
        }

        Set<Integer> excludedStatuses = Set.of(
                ApplicationConstants.STATUS_REJECTED,
                ApplicationConstants.STATUS_CANCELLED
        );

        // Task mới, chờ duyệt và đã hoàn thành đều giữ phần lượng đã chọn.
        // Chỉ task bị từ chối hoặc hủy mới trả lại lượng cho giao dịch GR.
        try (Stream<ReferenceQuantityProjection> stream =
                     taskLineRepo.sumAllocatedQuantityByReferenceIds(
                             context.getCompanyId(),
                             ApplicationConstants.WmsTaskType.PUT_AWAY.getCode(),
                             excludedStatuses,
                             ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                             transactionIds
                     )) {
            return stream.collect(Collectors.toMap(
                    ReferenceQuantityProjection::getRefId,
                    projection -> ObjectUtils.defaultIfNull(
                            projection.getQuantity(),
                            BigDecimal.ZERO
                    )
            ));
        }
    }

    private PutAwayHeaderQuantity summarizePutAwayHeader(
            List<WmsPutAwaySourceLineDTO> lines,
            Map<Long, BigDecimal> allocatedByTransaction
    ) {
        BigDecimal received = BigDecimal.ZERO;
        BigDecimal allocated = BigDecimal.ZERO;
        BigDecimal available = BigDecimal.ZERO;
        int availableLineCount = 0;

        for (WmsPutAwaySourceLineDTO line : lines) {
            BigDecimal lineReceived = ObjectUtils.defaultIfNull(
                    line.getQuantity(),
                    BigDecimal.ZERO
            );
            BigDecimal lineAllocated = allocatedByTransaction.getOrDefault(
                    line.getId(),
                    BigDecimal.ZERO
            );
            BigDecimal lineAvailable = lineReceived.subtract(lineAllocated).max(BigDecimal.ZERO);

            received = received.add(lineReceived);
            allocated = allocated.add(lineAllocated);
            available = available.add(lineAvailable);

            if (lineAvailable.compareTo(ApplicationConstants.EPSILON) > 0) {
                availableLineCount++;
            }
        }

        return new PutAwayHeaderQuantity(
                received,
                allocated,
                available,
                availableLineCount
        );
    }

    private WmsPutAwaySourceLineDTO toPutAwaySourceLineDTO(
            WmsPutAwaySourceLineDTO line,
            Map<Long, BigDecimal> allocatedByTransaction
    ) {
        BigDecimal allocated = allocatedByTransaction.getOrDefault(
                line.getId(),
                BigDecimal.ZERO
        );

        return WmsPutAwaySourceLineDTO.from(line, allocated);
    }

    private record PutAwayHeaderQuantity(
            BigDecimal received,
            BigDecimal allocated,
            BigDecimal available,
            int availableLineCount
    ) {

        private static PutAwayHeaderQuantity empty() {
            return new PutAwayHeaderQuantity(
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    BigDecimal.ZERO,
                    0
            );
        }
    }


    private Map<Long, BigDecimal> loadAllocatedPickingQuantity(
            RequestContext context,
            List<WmsPutAwaySourceLineDTO> sourceLines
    ) {
        Set<Long> transactionIds = sourceLines.stream()
                .map(WmsPutAwaySourceLineDTO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (transactionIds.isEmpty()) {
            return Map.of();
        }
        try (Stream<ReferenceQuantityProjection> stream =
                     taskLineRepo.sumAllocatedQuantityByReferenceIds(
                             context.getCompanyId(),
                             ApplicationConstants.WmsTaskType.PICKING.getCode(),
                             Set.of(ApplicationConstants.STATUS_REJECTED,
                                     ApplicationConstants.STATUS_CANCELLED),
                             ApplicationConstants.WmsTaskState.CANCELLED.getCode(),
                             transactionIds
                     )) {
            return stream.collect(Collectors.toMap(
                    ReferenceQuantityProjection::getRefId,
                    projection -> ObjectUtils.defaultIfNull(
                            projection.getQuantity(), BigDecimal.ZERO)
            ));
        }
    }

    private Map<Long, BigDecimal> loadPickedQuantity(
            RequestContext context,
            List<WmsPutAwaySourceLineDTO> sourceLines
    ) {
        Set<Long> transactionIds = sourceLines.stream()
                .map(WmsPutAwaySourceLineDTO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (transactionIds.isEmpty()) {
            return Map.of();
        }
        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                .streamAllByCompanyIdAndInvTransactionIdInAndStateIn(
                        context.getCompanyId(),
                        transactionIds,
                        Set.of(
                                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                                ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                        ))) {
            return stream.collect(Collectors.groupingBy(
                    WmsPickingExecution::getInvTransactionId,
                    Collectors.reducing(
                            BigDecimal.ZERO,
                            execution -> ObjectUtils.defaultIfNull(
                                    execution.getQuantity(), BigDecimal.ZERO),
                            BigDecimal::add
                    )
            ));
        }
    }

    private WmsPickingSourceHeaderDTO summarizePickingHeader(
            InvHeader header,
            List<WmsPutAwaySourceLineDTO> lines,
            Map<Long, BigDecimal> plannedByTransaction,
            Map<Long, BigDecimal> pickedByTransaction
    ) {
        BigDecimal issue = BigDecimal.ZERO;
        BigDecimal planned = BigDecimal.ZERO;
        BigDecimal picked = BigDecimal.ZERO;
        int availableLineCount = 0;
        for (WmsPutAwaySourceLineDTO line : lines) {
            BigDecimal lineIssue = ObjectUtils.defaultIfNull(line.getQuantity(), BigDecimal.ZERO);
            BigDecimal linePlanned = plannedByTransaction.getOrDefault(line.getId(), BigDecimal.ZERO);
            BigDecimal linePicked = pickedByTransaction.getOrDefault(line.getId(), BigDecimal.ZERO);
            issue = issue.add(lineIssue);
            planned = planned.add(linePlanned);
            picked = picked.add(linePicked);
            if (lineIssue.subtract(linePlanned).compareTo(ApplicationConstants.EPSILON) > 0) {
                availableLineCount++;
            }
        }
        return WmsPickingSourceHeaderDTO.from(
                header, availableLineCount, issue, planned, picked);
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

