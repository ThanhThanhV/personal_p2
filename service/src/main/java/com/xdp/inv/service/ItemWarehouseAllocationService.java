package com.xdp.inv.service;

import com.xdp.inv.integration.MdItemExchangeService;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.dto.projection.PickingLocationStock;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemLocationRepo;
import com.xdp.inv.repository.ItemWarehouseAllocationRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.utils.MapUtils;
import com.xdp.inv.utils.ValidateUtils;
import com.xdp.inv.wms.operation.model.PickingStockSource;
import com.xdp.inv.wms.operation.model.WmsPickingExecution;
import com.xdp.inv.wms.operation.model.WmsPickingExecutionCode;
import com.xdp.inv.wms.operation.model.WmsPickingIssueLink;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionCodeRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingExecutionRepo;
import com.xdp.inv.wms.operation.repository.WmsPickingIssueLinkRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskLineRepo;
import com.xdp.inv.wms.operation.repository.WmsTaskRepo;
import com.xdp.inv.wms.request.model.WmsRequestFulfillment;
import com.xdp.inv.wms.request.model.WmsRequestHeader;
import com.xdp.inv.wms.request.model.WmsRequestLine;
import com.xdp.inv.wms.request.repository.WmsRequestFulfillmentRepo;
import com.xdp.inv.wms.request.repository.WmsRequestHeaderRepo;
import com.xdp.inv.wms.request.repository.WmsRequestLineRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseAllocationDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AllocationPolicy;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AllocationState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.AccessLevel;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@Slf4j
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouseAllocationService {

    private record PickingClaim(
            WmsPickingExecution execution,
            BigDecimal quantity
    ) {
    }

    final ItemWarehouseAllocationRepo itemWarehouseAllocationRepo;
    final ItemWarehouseRepo itemWarehouseRepo;
    final ItemLocationRepo itemLocationRepo;
    final LotTransactionRepo lotTransactionRepo;
    final InvTransactionRepo invTransactionRepo;
    final MdInventoryCatalog mdCatalog;

    final ItemSiteService itemSiteService;
    final ItemWarehouseService itemWarehouseService;
    final LotService lotService;
    final MdItemExchangeService mdItemExchangeService;
    final ConfigService configService;
    final WmsRequestFulfillmentRepo fulfillmentRepo;
    final WmsRequestLineRepo requestLineRepo;
    final WmsRequestHeaderRepo requestHeaderRepo;
    final WmsPickingExecutionRepo pickingExecutionRepo;
    final WmsPickingExecutionCodeRepo pickingExecutionCodeRepo;
    final WmsPickingIssueLinkRepo pickingIssueLinkRepo;
    final WmsTaskRepo taskRepo;
    final LotExpiryValidationService expiryValidation;
    final GiDoReferenceService giDoReferences;
    final org.springframework.beans.factory.ObjectProvider<WmsTaskLineRepo> taskLineRepoProvider;

    private boolean isZero(BigDecimal val) {
        return val == null || val.abs().compareTo(ApplicationConstants.EPSILON) < 0;
    }

    record AllocationData(
            Long cid, boolean isCompany,
            List<InvTransaction> transactions,
            Map<Long, ItemDTO> itemDTOMap,
            Map<String, ItemWarehouse> itemWarehouseMap,
            Map<String, ItemSite> itemSiteMap,
            Map<Long, LotMasterDTO> lotMasterDTOMap,
            Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap,
            Map<Long, List<LotTransaction>> lotTransactionGroupMap,
            Map<Long, BigDecimal> lotQuantityMap,
            List<LotTransaction> lotTransactions
    ) {
    }

    /**
     * Chuẩn hóa vị trí tồn chính thức của giao dịch GI theo dòng REQ-GI tham chiếu.
     * Vị trí quét khi Picking là dữ liệu vật lý riêng, không được ghi đè vào bucket tồn.
     */
    @Transactional(readOnly = true)
    public void normalizeRequestGiStorage(
            RequestContext context,
            Collection<? extends BaseTransactionDTO> transactions
    ) {
        normalizeRequestGiStorage(context, null, transactions);
    }

    public boolean isDoPickingTransactions(
            RequestContext context,
            Collection<? extends BaseTransactionDTO> transactions
    ) {
        if (transactions == null || transactions.isEmpty() || context == null) {
            return false;
        }
        boolean hasDoRefType = transactions.stream()
                .anyMatch(t -> "DO".equalsIgnoreCase(t.getRefType()));
        if (hasDoRefType) {
            return false;
        }
        Set<Long> refIds = transactions.stream()
                .map(BaseTransactionDTO::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (refIds.isEmpty()) {
            return false;
        }
        WmsTaskLineRepo taskLineRepo = taskLineRepoProvider.getIfAvailable();
        if (taskLineRepo == null) {
            return false;
        }
        List<WmsTaskLine> lines = taskLineRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), refIds);
        return lines.stream().anyMatch(l -> "DO".equalsIgnoreCase(l.getRefType())
                || ApplicationConstants.TransactionType.DO.getValue().equalsIgnoreCase(l.getRefType()));
    }

    @Transactional(readOnly = true)
    public void normalizeDoPickingStorage(
            RequestContext context,
            InvHeader invHeader,
            Collection<? extends BaseTransactionDTO> transactions
    ) {
        if (transactions == null || transactions.isEmpty()) {
            return;
        }

        Set<Long> executionIds = transactions.stream()
                .map(BaseTransactionDTO::getPickingExecutionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Set<Long> taskLineIds = transactions.stream()
                .map(BaseTransactionDTO::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, WmsPickingExecution> executions = new HashMap<>();
        if (!executionIds.isEmpty()) {
            executions.putAll(loadPickingExecutions(context, executionIds));
        }
        if (!taskLineIds.isEmpty()) {
            try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                    .streamAllByCompanyIdAndTaskLineIdIn(context.getCompanyId(), taskLineIds)) {
                stream.filter(e -> Objects.equals(ApplicationConstants.STATUS_ACTIVE, e.getStatus()))
                        .forEach(e -> executions.putIfAbsent(e.getId(), e));
            }
        }

        WmsTaskLineRepo taskLineRepo = taskLineRepoProvider.getIfAvailable();
        Map<Long, WmsTaskLine> taskLineMap = (taskLineRepo != null && !taskLineIds.isEmpty())
                ? taskLineRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), taskLineIds).stream()
                .collect(Collectors.toMap(WmsTaskLine::getId, Function.identity()))
                : Map.of();

        for (BaseTransactionDTO transaction : transactions) {
            if (transaction.getPickingExecutionId() == null && transaction.getRefId() != null) {
                WmsPickingExecution found = executions.values().stream()
                        .filter(e -> Objects.equals(e.getTaskLineId(), transaction.getRefId()))
                        .findFirst()
                        .orElse(null);
                if (found != null) {
                    transaction.setPickingExecutionId(found.getId());
                }
            }
        }

        if (invHeader != null && !executions.isEmpty()) {
            validatePickingReferenceQuantity(context, invHeader, transactions, executions);
        }

        List<PickingClaim> claims = transactions.stream()
                .filter(transaction -> transaction.getPickingExecutionId() != null
                        && executions.containsKey(transaction.getPickingExecutionId()))
                .map(transaction -> new PickingClaim(
                        executions.get(transaction.getPickingExecutionId()), transaction.getQuantity()))
                .toList();
        if (!claims.isEmpty()) {
            validatePickingStock(context, claims);
        }

        transactions.forEach(transaction -> {
            WmsPickingExecution execution = transaction.getPickingExecutionId() != null
                    ? executions.get(transaction.getPickingExecutionId())
                    : null;
            if (execution != null) {
                transaction.setLotId(execution.getLotId());
                Long locId = execution.getInventoryLocationId() != null
                        ? execution.getInventoryLocationId()
                        : execution.getSourceLocationId();
                if (locId != null) {
                    transaction.setLocationId(locId);
                }
            }
            WmsTaskLine taskLine = taskLineMap.get(transaction.getRefId());
            if (taskLine != null && transaction.getRefHeaderCode() == null) {
                transaction.setRefHeaderCode(taskLine.getRefHeaderCode());
            }
            transaction.setLocationCode(null);
            transaction.setLocationName(null);
        });
    }

    @Transactional(readOnly = true)
    public void normalizeRequestGiStorage(
            RequestContext context,
            InvHeader invHeader,
            Collection<? extends BaseTransactionDTO> transactions
    ) {
        if (transactions == null || transactions.isEmpty()) {
            return;
        }

        restorePickingExecutionReferences(context, transactions);
        resolvePickingExecutionReferences(context, transactions);

        Set<Long> executionIds = transactions.stream()
                .map(BaseTransactionDTO::getPickingExecutionId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, WmsPickingExecution> executions = executionIds.isEmpty()
                ? Map.of()
                : loadPickingExecutions(context, executionIds);
        Set<Long> requestLineIds = transactions.stream()
                .map(BaseTransactionDTO::getRefId)
                .collect(Collectors.toSet());
        Map<Long, WmsRequestLine> requestLines = loadRequestGiLines(context, requestLineIds);
        Map<Long, WmsRequestHeader> requestHeaders = invHeader == null
                ? Map.of()
                : loadRequestGiHeaders(context, requestLines.values());
        if (invHeader != null && !executionIds.isEmpty()) {
            validatePickingReferenceQuantity(context, invHeader, transactions, executions);
        }

        List<PickingClaim> claims = transactions.stream()
                .filter(transaction -> transaction.getPickingExecutionId() != null
                        && executions.containsKey(transaction.getPickingExecutionId()))
                .map(transaction -> new PickingClaim(
                        executions.get(transaction.getPickingExecutionId()), transaction.getQuantity()))
                .toList();
        validatePickingStock(context, claims);

        transactions.forEach(transaction -> {
            WmsPickingExecution execution = transaction.getPickingExecutionId() != null
                    ? executions.get(transaction.getPickingExecutionId())
                    : null;
            WmsRequestLine requestLine = requireRequestGiLine(
                    transaction.getRefId(),
                    requestLines
            );
            if (transaction.getPickingExecutionId() != null
                    && (execution == null
                    || !Objects.equals(execution.getRequestLineId(), transaction.getRefId()))) {
                throw new BusinessException(ValidationCode.inv_header_validate_request_claim_not_found);
            }

            transaction.setLocationId(execution != null
                    ? execution.getInventoryLocationId()
                    : requestLine.getLocationId());
            if (execution != null) {
                transaction.setLotId(execution.getLotId());
            }
            if (invHeader != null) {
                validateRequestGiDraftReference(
                        transaction,
                        requestLine,
                        requestHeaders.get(requestLine.getHeaderId())
                );
            }
            if (transaction instanceof InvTransactionDTO invTransaction) {
                invTransaction.setPrdOrdId(requestLine.getPrdOrdId());
                invTransaction.setPrdOrdCode(requestLine.getPrdOrdCode());
            }
            transaction.setLocationCode(null);
            transaction.setLocationName(null);
        });
    }

    /** UI co the bo ID khi sua; chi khoi phuc lua chon cua dung dong va request cu. */
    private void restorePickingExecutionReferences(
            RequestContext context,
            Collection<? extends BaseTransactionDTO> transactions
    ) {
        Set<Long> transactionIds = transactions.stream()
                .filter(transaction -> transaction.getPickingExecutionId() == null)
                .map(BaseTransactionDTO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (transactionIds.isEmpty()) {
            return;
        }
        Map<Long, InvTransaction> stored = invTransactionRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), transactionIds).stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
        for (BaseTransactionDTO transaction : transactions) {
            if (transaction.getPickingExecutionId() != null || transaction.getId() == null) {
                continue;
            }
            InvTransaction previous = stored.get(transaction.getId());
            Long executionId = previous == null
                    ? null : previous.getPickingExecutionId();
            if (executionId != null) {
                if (!Objects.equals(previous.getRefId(), transaction.getRefId())) {
                    throw new BusinessException(ValidationCode.inv_header_validate_request_claim_not_found);
                }
                transaction.setPickingExecutionId(executionId);
            }
        }
    }

    /** Chan nguon da claim hoac vuot luong ngay khi luu; gom ca cac dong trung execution. */
    private void validatePickingReferenceQuantity(
            RequestContext context,
            InvHeader header,
            Collection<? extends BaseTransactionDTO> transactions,
            Map<Long, WmsPickingExecution> executions
    ) {
        if (executions.isEmpty()) {
            throw new BusinessException(ValidationCode.inv_header_validate_request_claim_not_found);
        }
        Map<Long, BigDecimal> linkedQuantities;
        try (Stream<WmsPickingIssueLink> links = pickingIssueLinkRepo
                .streamAllByCompanyIdAndPickingExecutionIdIn(context.getCompanyId(), executions.keySet())) {
            linkedQuantities = links
                    .filter(link -> Objects.equals(ApplicationConstants.STATUS_ACTIVE, link.getStatus()))
                    .filter(link -> header.getId() == null || !Objects.equals(header.getId(), link.getInvHeaderId()))
                    .collect(Collectors.groupingBy(
                            WmsPickingIssueLink::getPickingExecutionId,
                            Collectors.reducing(BigDecimal.ZERO,
                                    link -> MapUtils.safe(link.getQuantity()), BigDecimal::add)));
        }
        Map<Long, BigDecimal> requestedQuantities = new HashMap<>();
        for (BaseTransactionDTO transaction : transactions) {
            Long executionId = transaction.getPickingExecutionId();
            if (executionId == null) {
                continue;
            }
            WmsPickingExecution execution = executions.get(executionId);
            if (execution == null
                    || !Objects.equals(execution.getItemId(), transaction.getItemId())
                    || !Objects.equals(execution.getSiteId(), transaction.getSiteId())
                    || !Objects.equals(execution.getWarehouseId(), transaction.getWarehouseId())
                    || execution.getUnit() == null
                    || !execution.getUnit().equalsIgnoreCase(transaction.getUnit())
                    || !(ApplicationConstants.WmsFulfillmentState.PICKED.name().equals(execution.getState())
                    || ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name().equals(execution.getState()))) {
                throw new BusinessException(ValidationCode.inv_header_validate_request_claim_not_found);
            }
            BigDecimal quantity = MapUtils.safe(transaction.getQuantity());
            if (quantity.compareTo(ApplicationConstants.EPSILON) <= 0) {
                throw new BusinessException(ValidationCode.invalid_request);
            }
            BigDecimal requested = requestedQuantities.merge(executionId, quantity, BigDecimal::add);
            BigDecimal available = MapUtils.safe(execution.getQuantity())
                    .subtract(linkedQuantities.getOrDefault(executionId, BigDecimal.ZERO));
            if (requested.compareTo(available.add(ApplicationConstants.EPSILON)) > 0) {
                throw new BusinessException(ValidationCode.wms_fulfillment_validate_exceed_remaining);
            }
        }
    }

    private void resolvePickingExecutionReferences(
            RequestContext context,
            Collection<? extends BaseTransactionDTO> transactions
    ) {
        List<? extends BaseTransactionDTO> unresolved = transactions.stream()
                .filter(transaction -> transaction.getPickingExecutionId() == null)
                .filter(transaction -> transaction.getRefId() != null)
                .filter(transaction -> transaction.getRefHeaderCode() != null
                        && !transaction.getRefHeaderCode().isBlank())
                .toList();
        if (unresolved.isEmpty()) {
            return;
        }
        Set<String> taskCodes = unresolved.stream().map(BaseTransactionDTO::getRefHeaderCode)
                .collect(Collectors.toSet());
        Map<String, WmsTask> tasks = new HashMap<>();
        List<String> codes = taskCodes.stream().sorted().toList();
        for (int offset = 0; offset < codes.size(); offset += 1000) {
            Set<String> chunk = Set.copyOf(codes.subList(offset, Math.min(offset + 1000, codes.size())));
            taskRepo.findAllByCompanyIdAndCodeIn(context.getCompanyId(), chunk).stream()
                    .filter(task -> ApplicationConstants.WmsTaskType.PICKING.getCode().equals(task.getTaskType()))
                    .forEach(task -> tasks.put(task.getCode(), task));
        }
        Map<Long, List<WmsPickingExecution>> executionsByTask = new HashMap<>();
        List<Long> taskIds = tasks.values().stream().map(WmsTask::getId).distinct().sorted().toList();
        for (int offset = 0; offset < taskIds.size(); offset += 1000) {
            Set<Long> chunk = Set.copyOf(taskIds.subList(offset, Math.min(offset + 1000, taskIds.size())));
            try (Stream<WmsPickingExecution> stream = pickingExecutionRepo.streamAllByCompanyIdAndTaskIdInAndStateIn(
                    context.getCompanyId(), chunk, Set.of(ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                            ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name()))) {
                stream.filter(execution -> Objects.equals(ApplicationConstants.STATUS_ACTIVE, execution.getStatus()))
                        .forEach(execution -> executionsByTask.computeIfAbsent(execution.getTaskId(),
                                key -> new ArrayList<>()).add(execution));
            }
        }
        unresolved.forEach(transaction -> {
            WmsTask task = tasks.get(transaction.getRefHeaderCode());
            if (task != null) {
                // Khong tu chon mot luot lay bat ky khi tham chieu task chua du ro rang.
                WmsPickingExecution execution = findPickingExecution(
                        executionsByTask.getOrDefault(task.getId(), List.of()), transaction
                ).orElseThrow(() -> new BusinessException(
                        ValidationCode.inv_header_validate_request_claim_not_found
                ));
                transaction.setPickingExecutionId(execution.getId());
                transaction.setItemId(execution.getItemId());
                transaction.setSiteId(execution.getSiteId());
                transaction.setWarehouseId(execution.getWarehouseId());
                transaction.setLocationId(execution.getInventoryLocationId());
                transaction.setLotId(execution.getLotId());
            }
        });
    }

    private Optional<WmsPickingExecution> findPickingExecution(
            List<WmsPickingExecution> executions,
            BaseTransactionDTO transaction
    ) {
        List<WmsPickingExecution> candidates = executions.stream()
                .filter(execution -> Objects.equals(
                        ApplicationConstants.STATUS_ACTIVE, execution.getStatus()))
                .filter(execution -> Objects.equals(
                        execution.getRequestLineId(), transaction.getRefId()))
                .filter(execution -> transaction.getItemId() == null
                        || Objects.equals(execution.getItemId(), transaction.getItemId()))
                .filter(execution -> transaction.getSiteId() == null
                        || Objects.equals(execution.getSiteId(), transaction.getSiteId()))
                .filter(execution -> transaction.getWarehouseId() == null
                        || Objects.equals(execution.getWarehouseId(), transaction.getWarehouseId()))
                .filter(execution -> transaction.getLotId() == null
                        || Objects.equals(execution.getLotId(), transaction.getLotId()))
                .filter(execution -> transaction.getUnit() == null
                        || transaction.getUnit().equalsIgnoreCase(execution.getUnit()))
                .toList();
        if (candidates.size() == 1) {
            return Optional.of(candidates.getFirst());
        }

        List<WmsPickingExecution> locationMatches = candidates.stream()
                .filter(execution -> Objects.equals(
                        transaction.getLocationId(), execution.getSourceLocationId())
                        || Objects.equals(
                        transaction.getLocationId(), execution.getTargetLocationId())
                        || Objects.equals(
                        transaction.getLocationId(), execution.getInventoryLocationId()))
                .toList();
        return locationMatches.size() == 1
                ? Optional.of(locationMatches.getFirst())
                : Optional.empty();
    }

    /**
     * Chuẩn hóa cả phiếu GI nháp cũ trước khi validate/gửi duyệt.
     */
    @Transactional(readOnly = true)
    public void normalizeRequestGiStorageEntities(
            RequestContext context,
            Collection<InvTransaction> transactions
    ) {
        if (transactions == null || transactions.isEmpty()) {
            return;
        }

        Set<Long> requestLineIds = transactions.stream()
                .map(InvTransaction::getRefId)
                .collect(Collectors.toSet());
        Map<Long, WmsRequestLine> requestLines = loadRequestGiLines(context, requestLineIds);

        transactions.forEach(transaction -> {
            WmsRequestLine requestLine = requireRequestGiLine(transaction.getRefId(), requestLines);
            transaction.setLocationId(requestLine.getLocationId());
            transaction.setPrdOrdId(requestLine.getPrdOrdId());
            transaction.setPrdOrdCode(requestLine.getPrdOrdCode());
        });
    }

    /** Nap batch truoc tinh toan; nguon chinh thuc CONFIRM_ONLY khong doc/tru item_location. */
    private void validatePickingStock(RequestContext context, List<PickingClaim> claims) {
        if (claims.isEmpty()) {
            return;
        }
        List<WmsPickingExecution> physical = claims.stream()
                .map(PickingClaim::execution)
                .filter(e -> !PickingStockSource.isOfficial(e.getStockSource())
                        || ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode()
                                .equals(e.getLocationMode()))
                .toList();
        Map<PickingStockKey, BigDecimal> remainingPhysical = loadPickingLocationStocks(context, physical);
        Set<Long> officialLotIds = claims.stream().map(PickingClaim::execution)
                .filter(e -> PickingStockSource.isOfficial(e.getStockSource()))
                .map(WmsPickingExecution::getLotId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, LotMasterDTO> lots = officialLotIds.isEmpty()
                ? Map.of()
                : lotService.getLotMasterDTOByIds(context, officialLotIds);
        Map<Long, BigDecimal> remainingLots = new HashMap<>();
        lots.forEach((id, lot) -> remainingLots.put(id, MapUtils.safe(lot.getAvailable())));
        for (PickingClaim claim : claims) {
            WmsPickingExecution execution = claim.execution();
            if (execution.getLotId() == null) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_found);
            }
            // Hai nguon cung lo phai dung chung so du; khong chi tru phan OFFICIAL_STOCK.
            if (officialLotIds.contains(execution.getLotId())) {
                LotMasterDTO lot = lots.get(execution.getLotId());
                if (lot == null
                        || !Objects.equals(lot.getItemId(), execution.getItemId())
                        || !Objects.equals(lot.getSiteId(), execution.getSiteId())
                        || !Objects.equals(lot.getWarehouseId(), execution.getWarehouseId())
                        || !Objects.equals(lot.getLocationId(), execution.getInventoryLocationId())
                        || !LotService.isNotExpired(lot.getExpiredDate(), context.getRequestTime() != null
                                ? context.getRequestTime() : Instant.now())
                        || remainingLots.getOrDefault(execution.getLotId(), BigDecimal.ZERO)
                                .compareTo(MapUtils.safe(claim.quantity()).subtract(ApplicationConstants.EPSILON)) < 0) {
                    throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity);
                }
                remainingLots.computeIfPresent(execution.getLotId(),
                        (id, value) -> value.subtract(MapUtils.safe(claim.quantity())));
            }
            if (PickingStockSource.isOfficial(execution.getStockSource())
                    && !ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode()
                            .equals(execution.getLocationMode())) {
                continue;
            }

            Long location = physicalLocation(execution);
            PickingStockKey key = new PickingStockKey(
                    execution.getSiteId(), execution.getWarehouseId(), location,
                    execution.getItemId(), execution.getLotId());
            BigDecimal available = remainingPhysical.getOrDefault(key, BigDecimal.ZERO);
            if (location == null
                    || available.compareTo(MapUtils.safe(claim.quantity()).subtract(ApplicationConstants.EPSILON)) < 0) {
                throw new BusinessException(ValidationCode.item_location_validate_not_enough_on_hand);
            }
            remainingPhysical.put(key, available.subtract(MapUtils.safe(claim.quantity())));
        }
    }

    private static Long physicalLocation(WmsPickingExecution execution) {
        return ApplicationConstants.PickingLocationMode.MOVE_TO_STAGING.getCode()
                .equals(execution.getLocationMode())
                ? execution.getTargetLocationId()
                : execution.getSourceLocationId();
    }

    /** Nap projection theo chunk truoc vong xu ly; gom du khoa de khong query theo tung dong. */
    private Map<PickingStockKey, BigDecimal> loadPickingLocationStocks(
            RequestContext context, Collection<WmsPickingExecution> executions) {
        List<PickingStockKey> keys = executions.stream().map(PickingStockKey::of)
                .filter(key -> key.siteId() != null && key.warehouseId() != null && key.locationId() != null
                        && key.itemId() != null && key.lotId() != null).distinct().toList();
        Map<PickingStockKey, BigDecimal> result = new HashMap<>();
        for (int offset = 0; offset < keys.size(); offset += 500) {
            List<PickingStockKey> chunk = keys.subList(offset, Math.min(offset + 500, keys.size()));
            Set<PickingStockKey> chunkKeys = Set.copyOf(chunk);
            Set<Long> sites = chunk.stream().map(PickingStockKey::siteId).collect(Collectors.toSet());
            Set<Long> warehouses = chunk.stream().map(PickingStockKey::warehouseId).collect(Collectors.toSet());
            Set<Long> locations = chunk.stream().map(PickingStockKey::locationId).collect(Collectors.toSet());
            Set<Long> items = chunk.stream().map(PickingStockKey::itemId).collect(Collectors.toSet());
            Set<Long> lots = chunk.stream().map(PickingStockKey::lotId).collect(Collectors.toSet());
            for (PickingLocationStock stock : itemLocationRepo.findPickingStocks(
                    context.getCompanyId(), sites, warehouses, locations, items, lots)) {
                PickingStockKey key = new PickingStockKey(stock.siteId(), stock.warehouseId(), stock.locationId(),
                        stock.itemId(), stock.lotId());
                // Cong cac row cung khoa; chi nhan khoa cua chunk de khong dem lai o chunk khac.
                if (chunkKeys.contains(key)) {
                    result.merge(key, MapUtils.safe(stock.onHand()), BigDecimal::add);
                }
            }
        }
        return result;
    }

    private record PickingStockKey(Long siteId, Long warehouseId, Long locationId, Long itemId, Long lotId) {
        private static PickingStockKey of(WmsPickingExecution execution) {
            return new PickingStockKey(execution.getSiteId(), execution.getWarehouseId(), physicalLocation(execution),
                    execution.getItemId(), execution.getLotId());
        }
    }

    private Map<Long, WmsPickingExecution> loadPickingExecutions(
            RequestContext context,
            Set<Long> referenceIds
    ) {
        if (referenceIds.contains(null)) {
            throw new BusinessException(ValidationCode.inv_header_validate_request_claim_not_found);
        }
        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                .streamAllByCompanyIdAndIdIn(context.getCompanyId(), referenceIds)) {
            return stream
                    .filter(execution -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE, execution.getStatus()))
                    .collect(Collectors.toMap(WmsPickingExecution::getId, Function.identity()));
        }
    }

    private Map<Long, WmsRequestLine> loadRequestGiLines(
            RequestContext context,
            Set<Long> requestLineIds
    ) {
        if (requestLineIds.contains(null)) {
            throw new BusinessException(ValidationCode.inv_header_validate_request_claim_not_found);
        }

        try (Stream<WmsRequestLine> stream = requestLineRepo.streamAllByCompanyIdAndIdIn(
                context.getCompanyId(),
                requestLineIds
        )) {
            return stream.collect(Collectors.toMap(WmsRequestLine::getId, Function.identity()));
        }
    }

    private Map<Long, WmsRequestHeader> loadRequestGiHeaders(
            RequestContext context,
            Collection<WmsRequestLine> requestLines
    ) {
        Set<Long> headerIds = requestLines.stream()
                .map(WmsRequestLine::getHeaderId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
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

    private void validateRequestGiDraftReference(
            BaseTransactionDTO transaction,
            WmsRequestLine requestLine,
            WmsRequestHeader requestHeader
    ) {
        boolean validRequest = requestHeader != null
                && ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(requestHeader.getType());
        if (!validRequest) {
            throw new BusinessException(ValidationCode.wms_fulfillment_validate_invalid_state);
        }

        boolean validDimension = Objects.equals(transaction.getItemId(), requestLine.getItemId())
                && Objects.equals(transaction.getSiteId(), requestLine.getSiteId())
                && Objects.equals(transaction.getWarehouseId(), requestLine.getWarehouseId())
                && Objects.equals(transaction.getLocationId(), requestLine.getLocationId())
                && (requestLine.getLotId() == null
                || Objects.equals(transaction.getLotId(), requestLine.getLotId()))
                && (requestLine.getUnit() == null
                || requestLine.getUnit().equalsIgnoreCase(transaction.getUnit()));
        if (!validDimension) {
            throw new BusinessException(
                    ValidationCode.item_warehouse_allocation_validate_invalid_parent
            );
        }
    }

    private WmsRequestLine requireRequestGiLine(
            Long requestLineId,
            Map<Long, WmsRequestLine> requestLines
    ) {
        return Optional.ofNullable(requestLines.get(requestLineId))
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.inv_header_validate_request_claim_not_found
                ));
    }

    private AllocationData initContext(RequestContext context, InvHeader header) {
        Long cid = context.getCompanyId();
        boolean isCompany = configService.isCompany(context);

        List<InvTransaction> transactions;
        try (Stream<InvTransaction> s = invTransactionRepo.findByCompanyIdAndInvHeaderId(cid, header.getId())) {
            transactions = s.toList();
        }

        if (transactions.isEmpty()) {
            return new AllocationData(
                    cid, isCompany, List.of(),
                    Map.of(), Map.of(), Map.of(), Map.of(),
                    Map.of(), Map.of(), Map.of(), List.of()
            );
        }

        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> transIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();

        for (InvTransaction t : transactions) {
            itemIds.add(t.getItemId());
            siteIds.add(t.getSiteId());
            warehouseIds.add(t.getWarehouseId());
            transIds.add(t.getId());
        }

        Map<Long, ItemDTO> itemDTOMap = mdCatalog.itemsByIds(context, itemIds);

        Map<String, ItemWarehouse> itemWarehouseMap = itemWarehouseService
                .getItemWarehouseByIdsMap(cid, itemIds, warehouseIds, siteIds);

        Map<String, ItemSite> itemSiteMap = itemSiteService
                .loadItemSiteMapByIds(cid, itemIds, siteIds, isCompany);

        Map<Long, List<LotTransaction>> lotTransactionGroupMap = new HashMap<>();
        Map<Long, BigDecimal> lotQuantityMap = new HashMap<>();
        List<LotTransaction> lotTransactions = new ArrayList<>();

        try (Stream<LotTransaction> s = lotTransactionRepo.findByCompanyIdAndInvTransactionIdIn(cid, transIds)) {
            s.forEach(lot -> {
                if (ObjectUtils.isNotEmpty(lot.getLotId())) {
                    lotIds.add(lot.getLotId());
                }
                lotTransactions.add(lot);
                lotTransactionGroupMap.computeIfAbsent(lot.getInvTransactionId(), k -> new ArrayList<>()).add(lot);

                BigDecimal qty = MapUtils.safe(lot.getQuantity());
                lotQuantityMap.merge(lot.getInvTransactionId(), qty, BigDecimal::add);
            });
        }

        // Lot dich danh
        Map<Long, LotMasterDTO> lotMasterDTOMap = lotService.getLotMasterDTOByIds(context, lotIds);

        // Lot theo key (itemId, siteId, warehouseId, locationId) -> de dung cho truong hop khong phai lot method ma van co lot transaction
        Map<String, List<LotMasterDTO>> lotMasterDTOGroupByMap = lotService
                .getLotMasterDTOGroupByIds(context, itemIds, siteIds, warehouseIds);

        return new AllocationData(
                cid, isCompany, transactions,
                itemDTOMap, itemWarehouseMap, itemSiteMap,
                lotMasterDTOMap, lotMasterDTOGroupByMap,
                lotTransactionGroupMap, lotQuantityMap, lotTransactions
        );
    }

    /**
     * Gửi duyệt GI: chốt lại plan DO trước khi ghi lô/giữ, rồi chuyển lượng SO → GI hoặc claim từ available.
     * Đây chưa phải thực xuất: onHand chỉ giảm ở calculation khi ghi sổ. SO là parent, DO chỉ làm tham chiếu.
     * Tính đủ cả batch trong bộ nhớ và saveAll cuối transaction; lỗi một dòng phải rollback cả chuyển giữ.
     */
    @Transactional
    public void processGI(RequestContext context, InvHeader header) {
        if (ObjectUtils.isEmpty(header)) return;

        boolean isCancelDocument = ValidateUtils.isCancelDocument(
                header.getTransaction(),
                header.getRefType()
        );
        if (isCancelDocument) return;

        AllocationData data = initContext(context, header);
        if (ObjectUtils.isEmpty(data.transactions())) return;

        List<ItemWarehouseAllocation> allocations = new ArrayList<>();
        // Dưới khóa workflow, đọc lại DO/SO một batch trước mọi ghi lô, giữ tồn hoặc gọi workflow ngoài.
        // Plan gắn parent theo ID dòng GI để nhiều GI không mượn chéo giữ, lượng đã quy đổi về đơn vị gốc.
        GiDoReferenceService.DoIssuePlan doIssuePlan = giDoReferences.validateDoReference(context, header);
        Map<Long, ItemWarehouseAllocation> soParents = doIssuePlan.parents();
        Map<Long, ItemWarehouseAllocation> claimedSoParents = new HashMap<>();

        for (InvTransaction tran : data.transactions()) {
            // Process LOT va Tinh gia trung binh
            processLotAndCostForTransaction(context, data, tran);

            // Tao key de lay ItemWarehouse, neu LocationId khong co thi se lay theo WarehouseId
            String key = giDoReferences.supportsDoReference(header)
                    ? itemWarehouseService.buildItemWarehouseKey(data.itemDTOMap().get(tran.getItemId()).getUnit(),
                    tran.getItemId(), tran.getSiteId(), tran.getWarehouseId(), tran.getLocationId())
                    : itemWarehouseService.buildItemWarehouseKey(tran);

            ItemWarehouse itemWarehouse = data.itemWarehouseMap().get(key);

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                ItemDTO item = data.itemDTOMap().get(tran.getItemId());
                String itemCode = item != null ? item.getCode() : String.valueOf(tran.getItemId());
                if (itemCode == null) {
                    itemCode = "";
                }
                String itemName = item != null ? item.getName() : "";
                throw new BusinessException(
                        ValidationCode.item_warehouse_validate_not_found_detail,
                        itemCode, itemName, tran.getWarehouseId()
                );
            }

            // Tinh quantity tu LotTransaction, neu khong co LotTransaction thi lay quantity tu InvTransaction
            List<LotTransaction> lotTrans =
                    data.lotTransactionGroupMap().get(tran.getId());

            BigDecimal qty = ObjectUtils.isEmpty(lotTrans)
                    ? doIssuePlan.quantities().getOrDefault(tran.getId(), MapUtils.safe(tran.getQuantity()))
                    : lotTrans.stream()
                    .map(LotTransaction::getQuantity)
                    .map(MapUtils::safe)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);

            BigDecimal available = MapUtils.safe(itemWarehouse.getAvailable());

            ItemWarehouseAllocation soParent = soParents.get(tran.getId());
            if (soParent == null && available.compareTo(qty) < 0) {
                ItemDTO item = data.itemDTOMap().get(tran.getItemId());
                String itemCode = item != null ? item.getCode() : String.valueOf(tran.getItemId());
                if (itemCode == null) {
                    itemCode = "";
                }
                String itemName = item != null ? item.getName() : "";
                throw new BusinessException(
                        ValidationCode.item_warehouse_validate_not_enough_detail,
                        itemCode, itemName, available, qty
                );
            }

            // Tao thong tin Giu Kho
            ItemWarehouseAllocation allocation = ItemWarehouseAllocation.ofGI(
                    context, itemWarehouse.getId(), tran, qty);
            if (soParent != null) {
                // Chuyển trực tiếp giữ SO sang GI; DO không tạo allocation, tổng allocated không đổi.
                soParent.setRemainingQuantity(MapUtils.safe(soParent.getRemainingQuantity()).subtract(qty));
                soParent.setExecutedQuantity(MapUtils.safe(soParent.getExecutedQuantity()).add(qty));
                updateAllocationState(soParent);
                claimedSoParents.put(soParent.getId(), soParent);
                allocation.setRefId(soParent.getId());
                BigDecimal allocatedSo = MapUtils.safe(itemWarehouse.getAllocatedSo());
                if (allocatedSo.compareTo(qty) < 0) {
                    throw new BusinessException(ValidationCode.gi_so_hold_duplicate);
                }
                itemWarehouse.setAllocatedSo(allocatedSo.subtract(qty));
            }
            allocations.add(allocation);

            // Update Ton kho
            updateWarehouseAllocation(itemWarehouse, ApplicationConstants.AllocationType.GI, qty);

            // Ghi nhan gia Trung binh
            // applyAvgCostIfNeeded(data, tran);
        }

        // Chốt parent SO, child GI và bucket sau toàn bộ vòng tính trên cùng transaction, không save từng dòng.
        if (!claimedSoParents.isEmpty()) {
            itemWarehouseAllocationRepo.saveAll(claimedSoParents.values());
        }
        itemWarehouseAllocationRepo.saveAll(allocations);
        itemWarehouseRepo.saveAll(data.itemWarehouseMap().values());
        lotTransactionRepo.saveAll(data.lotTransactions());
        invTransactionRepo.saveAll(data.transactions());
    }

    /**
     * Claim reservations owned by REQ-GI without increasing allocatedGi.
     */
    @Transactional
    public void claimRequestGI(RequestContext context, InvHeader header) {
        claimRequestGI(context, header, true);
    }

    /**
     * Claim reservation của REQ-GI theo profile WMS đã snapshot trên chứng từ.
     * Khi Logistics bật, chỉ lượng Picking thực tế mới được claim. Khi Logistics
     * tắt, GI claim trực tiếp allocation cha của request mà không giữ kho lần hai.
     */
    @Transactional
    public void claimRequestGI(
            RequestContext context,
            InvHeader header,
            boolean requirePicking
    ) {
        AllocationData data = initContext(context, header);

        if (data.transactions().isEmpty()) {
            return;
        }

        Set<Long> requestLineIds = data.transactions().stream()
                .map(InvTransaction::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        List<WmsPickingExecution> pickedExecutions;
        try (Stream<WmsPickingExecution> stream = requirePicking
                ? pickingExecutionRepo.streamAllByCompanyIdAndRequestLineIdInAndStateIn(
                context.getCompanyId(),
                requestLineIds,
                Set.of(
                        ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                        ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name()
                ))
                : Stream.empty()) {
            pickedExecutions = stream
                    .filter(execution -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE, execution.getStatus()))
                    .sorted(Comparator.comparing(WmsPickingExecution::getId))
                    .toList();
        }
        Map<Long, List<WmsPickingExecution>> pickedByRequestLine = pickedExecutions.stream()
                .collect(Collectors.groupingBy(
                        WmsPickingExecution::getRequestLineId,
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        Map<Long, WmsRequestLine> requestLineMap;

        try (Stream<WmsRequestLine> stream = requestLineRepo
                .streamAllByCompanyIdAndIdIn(context.getCompanyId(), requestLineIds)) {
            requestLineMap = stream.collect(Collectors.toMap(
                    WmsRequestLine::getId,
                    Function.identity()
            ));
        }

        Set<Long> requestHeaderIds = requestLineMap.values().stream()
                .map(WmsRequestLine::getHeaderId)
                .collect(Collectors.toSet());

        Map<Long, WmsRequestHeader> requestHeaderMap;

        try (Stream<WmsRequestHeader> stream = requestHeaderRepo
                .streamAllByCompanyIdAndIdIn(context.getCompanyId(), requestHeaderIds)) {
            requestHeaderMap = stream.collect(Collectors.toMap(
                    WmsRequestHeader::getId,
                    Function.identity()
            ));
        }

        Map<Long, List<ItemWarehouseAllocation>> parentAllocationsByLine = itemWarehouseAllocationRepo
                .findData(
                        context.getCompanyId(),
                        Set.of(-1L),
                        requestLineIds,
                        ApplicationConstants.AllocationType.REQ_GI.getValue(),
                        Set.of(
                                AllocationState.CANCELLED.name(),
                                AllocationState.RELEASED.name()
                        )
                )
                .sorted(Comparator.comparing(ItemWarehouseAllocation::getId))
                .collect(Collectors.groupingBy(
                        ItemWarehouseAllocation::getTransactionId,
                        LinkedHashMap::new,
                        Collectors.toList()
                ));

        Set<Long> pickingExecutionIds = pickedExecutions.stream()
                .map(WmsPickingExecution::getId)
                .collect(Collectors.toSet());
        Map<Long, BigDecimal> linkedByExecution;
        try (Stream<WmsPickingIssueLink> stream = pickingExecutionIds.isEmpty()
                ? Stream.empty()
                : pickingIssueLinkRepo.streamAllByCompanyIdAndPickingExecutionIdIn(
                context.getCompanyId(),
                pickingExecutionIds
        )) {
            linkedByExecution = stream
                    .filter(link -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE,
                            link.getStatus()
                    ))
                    .collect(Collectors.groupingBy(
                            WmsPickingIssueLink::getPickingExecutionId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    link -> MapUtils.safe(link.getQuantity()),
                                    BigDecimal::add
                            )
                    ));
        }

        Set<Long> alreadyClaimedTransactionIds;

        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndInvHeaderId(context.getCompanyId(), header.getId())) {
            alreadyClaimedTransactionIds = stream
                    .filter(this::isActiveFulfillment)
                    .map(WmsRequestFulfillment::getInvTransactionId)
                    .collect(Collectors.toSet());
        }

        List<WmsRequestFulfillment> links = new ArrayList<>();
        List<WmsPickingIssueLink> pickingLinks = new ArrayList<>();
        List<PickingClaim> stockClaims = new ArrayList<>();
        List<ItemWarehouseAllocation> parents = new ArrayList<>();
        List<ItemWarehouseAllocation> children = new ArrayList<>();
        Set<Long> candidateLotIds = pickedExecutions.stream().map(WmsPickingExecution::getLotId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        LotExpiryValidationService.ExpiryBatch expiryBatch = requirePicking
                ? expiryValidation.prepare(context, candidateLotIds) : null;

        for (InvTransaction tran : data.transactions()) {
            if (alreadyClaimedTransactionIds.contains(tran.getId())) {
                continue;
            }

            WmsRequestLine requestLine = validateOutboundReference(
                    tran,
                    tran.getRefId(),
                    requestLineMap,
                    requestHeaderMap
            );

            List<ItemWarehouseAllocation> parentAllocations = parentAllocationsByLine
                    .getOrDefault(requestLine.getId(), List.of());

            Map<Long, ItemWarehouseAllocation> parentById = parentAllocations.stream()
                    .collect(Collectors.toMap(
                            ItemWarehouseAllocation::getId,
                            Function.identity()
                    ));

            BigDecimal remainingClaim = MapUtils.safe(tran.getQuantity());

            if (remainingClaim.compareTo(ApplicationConstants.EPSILON) < 0) {
                throw new BusinessException(ValidationCode.invalid_request);
            }

            if (!requirePicking) {
                for (ItemWarehouseAllocation parent : parentAllocations) {
                    boolean sameOfficialBucket =
                            Objects.equals(parent.getItemId(), tran.getItemId())
                                    && Objects.equals(parent.getSiteId(), tran.getSiteId())
                                    && Objects.equals(parent.getWarehouseId(), tran.getWarehouseId())
                                    && Objects.equals(parent.getLocationId(), tran.getLocationId());
                    if (!sameOfficialBucket) {
                        continue;
                    }

                    BigDecimal selected = remainingClaim.min(
                            MapUtils.safe(parent.getRemainingQuantity())
                    );
                    if (selected.compareTo(ApplicationConstants.EPSILON) <= 0) {
                        continue;
                    }

                    claimParentAllocation(parent, selected);

                    ItemWarehouseAllocation child = ItemWarehouseAllocation.ofGI(
                            context,
                            parent.getItemWarehouseId(),
                            tran,
                            selected
                    );
                    child.setRefId(parent.getId());

                    parents.add(parent);
                    children.add(child);
                    links.add(WmsRequestFulfillment.claimed(
                            context,
                            parent.getHeaderId(),
                            parent.getTransactionId(),
                            parent,
                            header,
                            tran,
                            child,
                            selected
                    ));

                    remainingClaim = remainingClaim.subtract(selected);
                    if (remainingClaim.compareTo(ApplicationConstants.EPSILON) <= 0) {
                        break;
                    }
                }

                if (remainingClaim.compareTo(ApplicationConstants.EPSILON) > 0) {
                    throw new BusinessException(
                            ValidationCode.wms_fulfillment_validate_exceed_remaining
                    );
                }
                continue;
            }

            List<PickingClaim> selectedPicks = new ArrayList<>();
            Long selectedExecutionId = tran.getPickingExecutionId();
            for (WmsPickingExecution execution : pickedByRequestLine.getOrDefault(
                    requestLine.getId(), List.of())) {
                if (selectedExecutionId != null && !Objects.equals(selectedExecutionId, execution.getId())) {
                    continue;
                }
                ItemWarehouseAllocation parent = parentById.get(
                        execution.getRequestAllocationId()
                );
                boolean sameOfficialBucket = parent != null
                        && Objects.equals(execution.getInventoryStockId(), parent.getItemWarehouseId())
                        && Objects.equals(execution.getItemId(), tran.getItemId())
                        && Objects.equals(execution.getSiteId(), tran.getSiteId())
                        && Objects.equals(execution.getWarehouseId(), tran.getWarehouseId())
                        && Objects.equals(execution.getInventoryLocationId(), tran.getLocationId())
                        && Objects.equals(execution.getLotId(), tran.getLotId())
                        && Objects.equals(execution.getUnit(), tran.getUnit());
                if (!sameOfficialBucket) {
                    continue;
                }

                BigDecimal pickedAvailable = MapUtils.safe(execution.getQuantity())
                        .subtract(linkedByExecution.getOrDefault(
                                execution.getId(),
                                BigDecimal.ZERO
                        )).max(BigDecimal.ZERO);
                BigDecimal selected = remainingClaim.min(pickedAvailable);
                if (selected.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    continue;
                }

                selectedPicks.add(new PickingClaim(execution, selected));
                remainingClaim = remainingClaim.subtract(selected);
                if (remainingClaim.compareTo(ApplicationConstants.EPSILON) <= 0) {
                    break;
                }
            }

            if (remainingClaim.compareTo(ApplicationConstants.EPSILON) > 0) {
                throw new BusinessException(
                        ValidationCode.wms_fulfillment_validate_exceed_remaining
                );
            }
            expiryBatch.requireUsable(selectedPicks.stream()
                    .map(claim -> claim.execution().getLotId()).filter(Objects::nonNull)
                    .collect(Collectors.toSet()));
            stockClaims.addAll(selectedPicks);
            selectedPicks.forEach(claim -> linkedByExecution.merge(
                    claim.execution().getId(),
                    claim.quantity(),
                    BigDecimal::add
            ));

            Map<Long, List<PickingClaim>> picksByAllocation = selectedPicks.stream()
                    .collect(Collectors.groupingBy(claim ->
                            claim.execution().getRequestAllocationId()));

            for (Map.Entry<Long, List<PickingClaim>> entry : picksByAllocation.entrySet()) {
                ItemWarehouseAllocation parent = parentById.get(entry.getKey());
                BigDecimal claimedQuantity = entry.getValue().stream()
                        .map(PickingClaim::quantity)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                if (parent == null || claimedQuantity.compareTo(
                        MapUtils.safe(parent.getRemainingQuantity())
                                .add(ApplicationConstants.EPSILON)
                ) > 0) {
                    throw new BusinessException(
                            ValidationCode.wms_fulfillment_validate_exceed_remaining
                    );
                }

                claimParentAllocation(parent, claimedQuantity);

                ItemWarehouseAllocation child = ItemWarehouseAllocation.ofGI(
                        context,
                        parent.getItemWarehouseId(),
                        tran,
                        claimedQuantity
                );
                child.setRefId(parent.getId());

                parents.add(parent);
                children.add(child);
                links.add(WmsRequestFulfillment.claimed(
                        context,
                        parent.getHeaderId(),
                        parent.getTransactionId(),
                        parent,
                        header,
                        tran,
                        child,
                        claimedQuantity
                ));
                entry.getValue().forEach(claim -> pickingLinks.add(
                        WmsPickingIssueLink.of(
                                context,
                                claim.execution().getId(),
                                header.getId(),
                                tran.getId(),
                                claim.quantity()
                        )
                ));
            }
        }

        validatePickingStock(context, stockClaims);
        itemWarehouseAllocationRepo.saveAll(parents);
        itemWarehouseAllocationRepo.saveAll(children);
        fulfillmentRepo.saveAll(links);
        pickingIssueLinkRepo.saveAll(pickingLinks);
    }

    public boolean isDoPickingGoodsIssue(RequestContext context, InvHeader header) {
        if (header == null) {
            return false;
        }
        return isDoPickingGoodsIssue(context, header.getId());
    }

    public boolean isDoPickingGoodsIssue(RequestContext context, Long headerId) {
        if (headerId == null || context == null) {
            return false;
        }
        List<InvTransaction> transactions;
        try (Stream<InvTransaction> s = invTransactionRepo.findByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
            transactions = s.toList();
        }
        if (transactions.isEmpty()) {
            return false;
        }
        Set<Long> refIds = transactions.stream()
                .map(InvTransaction::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (refIds.isEmpty()) {
            return false;
        }
        WmsTaskLineRepo taskLineRepo = taskLineRepoProvider.getIfAvailable();
        if (taskLineRepo == null) {
            return false;
        }
        List<WmsTaskLine> lines = taskLineRepo.findAllByCompanyIdAndIdIn(context.getCompanyId(), refIds);
        return lines.stream().anyMatch(l -> "DO".equalsIgnoreCase(l.getRefType())
                || ApplicationConstants.TransactionType.DO.getValue().equalsIgnoreCase(l.getRefType()));
    }

    /**
     * Claim giu hang DO khi GI duoc tao tu Nhiem vu Lay hang (Picking).
     */
    @Transactional
    public void claimDoPickingGI(RequestContext context, InvHeader header) {
        AllocationData data = initContext(context, header);
        if (data.transactions().isEmpty()) {
            return;
        }

        Set<Long> taskLineIds = data.transactions().stream()
                .map(InvTransaction::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        WmsTaskLineRepo taskLineRepo = taskLineRepoProvider.getIfAvailable();
        if (taskLineRepo == null) {
            throw new BusinessException(ValidationCode.invalid_request);
        }

        Map<Long, WmsTaskLine> taskLineMap = taskLineRepo
                .findAllByCompanyIdAndIdIn(context.getCompanyId(), taskLineIds).stream()
                .collect(Collectors.toMap(WmsTaskLine::getId, Function.identity()));

        Set<Long> doTransIds = new HashSet<>();
        for (WmsTaskLine line : taskLineMap.values()) {
            Long doTranId = line.getRefLineId() != null ? line.getRefLineId() : line.getRefId();
            if (doTranId != null) {
                doTransIds.add(doTranId);
            }
        }

        Map<Long, ItemWarehouseAllocation> doAllocationMap = new HashMap<>();
        if (!doTransIds.isEmpty()) {
            try (Stream<ItemWarehouseAllocation> s = itemWarehouseAllocationRepo.findData(
                    context.getCompanyId(),
                    Set.of(-1L),
                    doTransIds,
                    ApplicationConstants.AllocationType.DO.getValue(),
                    Set.of(AllocationState.CANCELLED.name())
            )) {
                s.forEach(a -> doAllocationMap.put(a.getTransactionId(), a));
            }
            Set<Long> missingTransIds = doTransIds.stream()
                    .filter(id -> !doAllocationMap.containsKey(id))
                    .collect(Collectors.toSet());
            if (!missingTransIds.isEmpty()) {
                try (Stream<ItemWarehouseAllocation> s = itemWarehouseAllocationRepo.findData(
                        context.getCompanyId(),
                        Set.of(-1L),
                        missingTransIds,
                        ApplicationConstants.AllocationType.SO.getValue(),
                        Set.of(AllocationState.CANCELLED.name())
                )) {
                    s.forEach(a -> doAllocationMap.put(a.getTransactionId(), a));
                }
            }
        }

        Map<Long, List<WmsPickingExecution>> executionsByTaskLine = new HashMap<>();
        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                .streamAllByCompanyIdAndTaskLineIdIn(context.getCompanyId(), taskLineIds)) {
            stream.filter(e -> Objects.equals(ApplicationConstants.STATUS_ACTIVE, e.getStatus()))
                    .forEach(e -> executionsByTaskLine.computeIfAbsent(e.getTaskLineId(), k -> new ArrayList<>()).add(e));
        }

        Set<ItemWarehouseAllocation> updatedDoAllocations = new LinkedHashSet<>();
        List<ItemWarehouseAllocation> giAllocations = new ArrayList<>();
        List<WmsPickingIssueLink> pickingLinks = new ArrayList<>();
        List<PickingClaim> stockClaims = new ArrayList<>();

        for (InvTransaction tran : data.transactions()) {
            processLotAndCostForTransaction(context, data, tran);

            String key = itemWarehouseService.buildItemWarehouseKey(tran);
            ItemWarehouse itemWarehouse = data.itemWarehouseMap().get(key);
            if (itemWarehouse == null) {
                ItemDTO item = data.itemDTOMap().get(tran.getItemId());
                String itemCode = item != null ? item.getCode() : String.valueOf(tran.getItemId());
                String itemName = item != null ? item.getName() : "";
                throw new BusinessException(
                        ValidationCode.item_warehouse_validate_not_found_detail,
                        itemCode, itemName, tran.getWarehouseId()
                );
            }

            BigDecimal qty = MapUtils.safe(tran.getQuantity());
            WmsTaskLine taskLine = taskLineMap.get(tran.getRefId());
            Long doTranId = taskLine != null
                    ? (taskLine.getRefLineId() != null ? taskLine.getRefLineId() : taskLine.getRefId())
                    : null;
            ItemWarehouseAllocation doParent = doTranId != null ? doAllocationMap.get(doTranId) : null;

            ItemWarehouseAllocation allocation = ItemWarehouseAllocation.ofGI(
                    context, itemWarehouse.getId(), tran, qty);

            if (doParent != null) {
                claimParentAllocation(doParent, qty);
                updatedDoAllocations.add(doParent);
                allocation.setRefId(doParent.getId());
                updateWarehouseAllocation(itemWarehouse, ApplicationConstants.AllocationType.SO, qty.negate());
            } else {
                BigDecimal available = MapUtils.safe(itemWarehouse.getAvailable());
                if (available.compareTo(qty) < 0) {
                    ItemDTO item = data.itemDTOMap().get(tran.getItemId());
                    String itemCode = item != null ? item.getCode() : String.valueOf(tran.getItemId());
                    String itemName = item != null ? item.getName() : "";
                    throw new BusinessException(
                            ValidationCode.item_warehouse_validate_not_enough_detail,
                            itemCode, itemName, available, qty
                    );
                }
            }

            giAllocations.add(allocation);
            updateWarehouseAllocation(itemWarehouse, ApplicationConstants.AllocationType.GI, qty);

            Long executionId = tran.getPickingExecutionId();
            WmsPickingExecution pickedExec = null;
            if (executionId != null) {
                final Long targetExecId = executionId;
                pickedExec = executionsByTaskLine.values().stream()
                        .flatMap(List::stream)
                        .filter(e -> Objects.equals(e.getId(), targetExecId))
                        .findFirst()
                        .orElse(null);
            } else if (taskLine != null) {
                List<WmsPickingExecution> execList = executionsByTaskLine.get(taskLine.getId());
                if (execList != null && !execList.isEmpty()) {
                    pickedExec = execList.getFirst();
                    executionId = pickedExec.getId();
                    tran.setPickingExecutionId(executionId);
                }
            }

            if (executionId != null) {
                pickingLinks.add(WmsPickingIssueLink.of(
                        context,
                        executionId,
                        header.getId(),
                        tran.getId(),
                        qty
                ));
                if (pickedExec != null) {
                    stockClaims.add(new PickingClaim(pickedExec, qty));
                }
            }
        }

        if (!stockClaims.isEmpty()) {
            validatePickingStock(context, stockClaims);
        }
        if (!updatedDoAllocations.isEmpty()) {
            itemWarehouseAllocationRepo.saveAll(updatedDoAllocations);
        }
        itemWarehouseAllocationRepo.saveAll(giAllocations);
        itemWarehouseRepo.saveAll(data.itemWarehouseMap().values());
        lotTransactionRepo.saveAll(data.lotTransactions());
        invTransactionRepo.saveAll(data.transactions());
        if (!pickingLinks.isEmpty()) {
            pickingIssueLinkRepo.saveAll(pickingLinks);
        }
    }

    @Transactional
    public void completeDoPickingGI(RequestContext context, Long headerId) {
        List<ItemWarehouseAllocation> allocations = getAllocations(context, headerId);
        for (ItemWarehouseAllocation allocation : allocations) {
            if (ApplicationConstants.AllocationType.GI.getValue().equals(allocation.getType())) {
                allocation.setExecutedQuantity(MapUtils.safe(allocation.getReservedQuantity()));
                allocation.setRemainingQuantity(BigDecimal.ZERO);
                allocation.setState(ApplicationConstants.AllocationState.EXECUTED.name());
                allocation.setModifiedDate(Instant.now());
                allocation.setUpdateBy(context.getRequester());
            }
        }
        if (!allocations.isEmpty()) {
            itemWarehouseAllocationRepo.saveAll(allocations);
        }
        completePickingIssueLinks(context, headerId);
    }

    @Transactional
    public void cancelDoPickingGI(RequestContext context, Long headerId) {
        List<ItemWarehouseAllocation> giAllocations = getAllocations(context, headerId);
        if (giAllocations.isEmpty()) {
            return;
        }

        Set<Long> parentIds = giAllocations.stream()
                .map(ItemWarehouseAllocation::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouseAllocation> parentMap = new HashMap<>();
        if (!parentIds.isEmpty()) {
            try (Stream<ItemWarehouseAllocation> s = itemWarehouseAllocationRepo.findByCompanyIdAndIdIn(context.getCompanyId(), parentIds)) {
                s.forEach(p -> parentMap.put(p.getId(), p));
            }
        }

        Set<Long> stockIds = giAllocations.stream()
                .map(ItemWarehouseAllocation::getItemWarehouseId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        Map<Long, ItemWarehouse> stockMap = new HashMap<>();
        if (!stockIds.isEmpty()) {
            try (Stream<ItemWarehouse> s = itemWarehouseRepo.findByCompanyIdAndIdIn(context.getCompanyId(), stockIds)) {
                s.forEach(st -> stockMap.put(st.getId(), st));
            }
        }

        for (ItemWarehouseAllocation giAlloc : giAllocations) {
            BigDecimal qty = MapUtils.safe(giAlloc.getRemainingQuantity());
            if (isZero(qty)) {
                qty = MapUtils.safe(giAlloc.getReservedQuantity());
            }

            ItemWarehouse stock = stockMap.get(giAlloc.getItemWarehouseId());
            if (stock != null) {
                cancelWarehouseAllocation(stock, ApplicationConstants.AllocationType.GI, qty);
                if (giAlloc.getRefId() != null && parentMap.containsKey(giAlloc.getRefId())) {
                    updateWarehouseAllocation(stock, ApplicationConstants.AllocationType.SO, qty);
                }
            }

            if (giAlloc.getRefId() != null) {
                ItemWarehouseAllocation parent = parentMap.get(giAlloc.getRefId());
                if (parent != null) {
                    parent.setExecutedQuantity(MapUtils.safe(parent.getExecutedQuantity()).subtract(qty).max(BigDecimal.ZERO));
                    parent.setRemainingQuantity(MapUtils.safe(parent.getRemainingQuantity()).add(qty));
                    updateAllocationState(parent);
                }
            }

            giAlloc.updateStateCanceled(context);
        }

        if (!parentMap.isEmpty()) {
            itemWarehouseAllocationRepo.saveAll(parentMap.values());
        }
        itemWarehouseAllocationRepo.saveAll(giAllocations);
        if (!stockMap.isEmpty()) {
            itemWarehouseRepo.saveAll(stockMap.values());
        }

        List<WmsPickingIssueLink> pickingLinks;
        try (Stream<WmsPickingIssueLink> stream = pickingIssueLinkRepo
                .streamAllByCompanyIdAndInvHeaderId(context.getCompanyId(), headerId)) {
            pickingLinks = stream.filter(link -> Objects.equals(ApplicationConstants.STATUS_ACTIVE, link.getStatus())).toList();
        }
        if (!pickingLinks.isEmpty()) {
            pickingLinks.forEach(link -> link.cancel(context));
            pickingIssueLinkRepo.saveAll(pickingLinks);
        }
    }

    @Transactional
    public void cancelRequestGI(RequestContext context, Long headerId) {
        List<WmsRequestFulfillment> links = loadFulfillmentsByInvHeader(
                context,
                headerId
        );

        if (links.isEmpty()) {
            return;
        }

        Set<Long> parentIds = links.stream()
                .map(WmsRequestFulfillment::getRequestAllocationId)
                .collect(Collectors.toSet());

        Set<Long> childIds = links.stream()
                .map(WmsRequestFulfillment::getDocumentAllocationId)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouseAllocation> parents = itemWarehouseAllocationRepo
                .findByCompanyIdAndIdIn(context.getCompanyId(), parentIds)
                .collect(Collectors.toMap(ItemWarehouseAllocation::getId, Function.identity()));

        Map<Long, ItemWarehouseAllocation> children = itemWarehouseAllocationRepo
                .findByCompanyIdAndIdIn(context.getCompanyId(), childIds)
                .collect(Collectors.toMap(ItemWarehouseAllocation::getId, Function.identity()));

        for (WmsRequestFulfillment link : links) {
            if (!isCancellableFulfillment(link)) {
                continue;
            }

            ItemWarehouseAllocation parent = parents.get(link.getRequestAllocationId());
            ItemWarehouseAllocation child = children.get(link.getDocumentAllocationId());
            BigDecimal returnQuantity = MapUtils.safe(link.getClaimedQuantity())
                    .subtract(MapUtils.safe(link.getIssuedQuantity()));

            if (parent != null) {
                parent.setExecutedQuantity(
                        MapUtils.safe(parent.getExecutedQuantity())
                                .subtract(returnQuantity)
                                .max(BigDecimal.ZERO)
                );

                parent.setRemainingQuantity(
                        MapUtils.safe(parent.getRemainingQuantity()).add(returnQuantity)
                );

                updateAllocationState(parent);
            }

            if (child != null) {
                child.updateStateCanceled(context);
            }

            link.setState(ApplicationConstants.WmsFulfillmentState.CANCELLED.name());
        }

        itemWarehouseAllocationRepo.saveAll(parents.values());
        itemWarehouseAllocationRepo.saveAll(children.values());
        fulfillmentRepo.saveAll(links);

        List<WmsPickingIssueLink> pickingLinks;
        try (Stream<WmsPickingIssueLink> stream = pickingIssueLinkRepo
                .streamAllByCompanyIdAndInvHeaderId(
                        context.getCompanyId(),
                        headerId
                )) {
            pickingLinks = stream
                    .filter(link -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE,
                            link.getStatus()
                    ))
                    .toList();
        }
        pickingLinks.forEach(link -> link.cancel(context));
        pickingIssueLinkRepo.saveAll(pickingLinks);
    }

    @Transactional
    public void completeRequestGI(RequestContext context, Long headerId) {
        List<WmsRequestFulfillment> currentLinks = loadFulfillmentsByInvHeader(
                context,
                headerId
        );

        if (currentLinks.isEmpty()) {
            return;
        }

        Set<Long> childAllocationIds = currentLinks.stream()
                .map(WmsRequestFulfillment::getDocumentAllocationId)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouseAllocation> childAllocationMap = itemWarehouseAllocationRepo
                .findByCompanyIdAndIdIn(context.getCompanyId(), childAllocationIds)
                .collect(Collectors.toMap(ItemWarehouseAllocation::getId, Function.identity()));

        Set<Long> parentAllocationIds = currentLinks.stream()
                .map(WmsRequestFulfillment::getRequestAllocationId)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouseAllocation> parentAllocationMap = itemWarehouseAllocationRepo
                .findByCompanyIdAndIdIn(context.getCompanyId(), parentAllocationIds)
                .collect(Collectors.toMap(ItemWarehouseAllocation::getId, Function.identity()));

        for (WmsRequestFulfillment link : currentLinks) {
            if (ApplicationConstants.WmsFulfillmentState.ISSUED.name().equals(link.getState())) {
                continue;
            }

            ItemWarehouseAllocation child = childAllocationMap.get(link.getDocumentAllocationId());

            if (child == null) {
                throw new BusinessException(
                        ValidationCode.item_warehouse_allocation_validate_invalid_parent
                );
            }

            BigDecimal issuedQuantity = MapUtils.safe(child.getExecutedQuantity());

            BigDecimal unissuedQuantity = MapUtils.safe(link.getClaimedQuantity())
                    .subtract(issuedQuantity)
                    .max(BigDecimal.ZERO);

            if (unissuedQuantity.compareTo(ApplicationConstants.EPSILON) >= 0) {
                ItemWarehouseAllocation parent = parentAllocationMap.get(
                        link.getRequestAllocationId()
                );

                if (parent == null) {
                    throw new BusinessException(
                            ValidationCode.item_warehouse_allocation_validate_invalid_parent
                    );
                }

                // Phần GI không post được trả lại request, nhưng allocatedGi không đổi.
                parent.setExecutedQuantity(
                        MapUtils.safe(parent.getExecutedQuantity())
                                .subtract(unissuedQuantity)
                                .max(BigDecimal.ZERO)
                );

                parent.setRemainingQuantity(
                        MapUtils.safe(parent.getRemainingQuantity()).add(unissuedQuantity)
                );

                updateAllocationState(parent);

                child.setReservedQuantity(issuedQuantity);
                child.setRemainingQuantity(BigDecimal.ZERO);
                child.setState(AllocationState.RELEASED.name());
            }

            link.setIssuedQuantity(issuedQuantity);
            BigDecimal executionVariance = issuedQuantity.subtract(
                    MapUtils.safe(link.getClaimedQuantity())
            );

            // Nếu đã duyệt variance thì giữ delta so với claim gốc, sau đó cộng
            // thêm chênh lệch thực tế khi post GI (nếu có).
            if (ApplicationConstants.WmsOutboundDecisionState.APPROVED.getCode()
                    .equals(link.getVarianceState())) {
                link.setVarianceQuantity(
                        MapUtils.safe(link.getVarianceQuantity()).add(executionVariance)
                );
            } else {
                link.setVarianceQuantity(executionVariance);
            }
            link.setState(ApplicationConstants.WmsFulfillmentState.ISSUED.name());
        }

        itemWarehouseAllocationRepo.saveAll(parentAllocationMap.values());
        itemWarehouseAllocationRepo.saveAll(childAllocationMap.values());
        fulfillmentRepo.saveAll(currentLinks);

        Set<Long> requestIds = currentLinks.stream()
                .map(WmsRequestFulfillment::getRequestHeaderId)
                .collect(Collectors.toSet());

        List<WmsRequestLine> requestLines = requestLineRepo
                .findAllByCompanyIdAndHeaderIdIn(context.getCompanyId(), requestIds);

        Set<Long> requestLineIds = requestLines.stream()
                .map(WmsRequestLine::getId)
                .collect(Collectors.toSet());

        Map<Long, BigDecimal> issuedByLine;

        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndRequestLineIdIn(context.getCompanyId(), requestLineIds)) {
            issuedByLine = stream
                    .filter(link -> ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                            .equals(link.getState()))
                    .filter(link -> ApplicationConstants.TransactionType.GI.getValue()
                            .equals(link.getDocumentType()))
                    .collect(Collectors.groupingBy(
                            WmsRequestFulfillment::getRequestLineId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    link -> MapUtils.safe(link.getIssuedQuantity()),
                                    BigDecimal::add
                            )
                    ));
        }

        // Gán lại từ tổng fulfillment để retry không cộng trùng executedQuantity.
        requestLines.forEach(line -> line.setExecutedQuantity(
                issuedByLine.getOrDefault(line.getId(), BigDecimal.ZERO)
        ));

        requestLineRepo.saveAll(requestLines);

        Map<Long, BigDecimal> requestedByRequest = requestLines.stream()
                .collect(Collectors.groupingBy(
                        WmsRequestLine::getHeaderId,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                line -> MapUtils.safe(line.getReqQuantity()),
                                BigDecimal::add
                        )
                ));

        Map<Long, BigDecimal> issuedByRequest = requestLines.stream()
                .collect(Collectors.groupingBy(
                        WmsRequestLine::getHeaderId,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                line -> MapUtils.safe(line.getExecutedQuantity()),
                                BigDecimal::add
                        )
                ));

        Map<Long, WmsRequestHeader> headers;

        try (Stream<WmsRequestHeader> stream = requestHeaderRepo
                .streamAllByCompanyIdAndIdIn(context.getCompanyId(), requestIds)) {
            headers = stream.collect(Collectors.toMap(
                    WmsRequestHeader::getId,
                    Function.identity()
            ));
        }

        headers.values().forEach(header -> updateRequestCompletionState(
                header,
                requestedByRequest.getOrDefault(header.getId(), BigDecimal.ZERO),
                issuedByRequest.getOrDefault(header.getId(), BigDecimal.ZERO)
        ));

        requestHeaderRepo.saveAll(headers.values());
        completePickingIssueLinks(context, headerId);
    }

    private void completePickingIssueLinks(
            RequestContext context,
            Long headerId
    ) {
        List<WmsPickingIssueLink> issueLinks;
        try (Stream<WmsPickingIssueLink> stream = pickingIssueLinkRepo
                .streamAllByCompanyIdAndInvHeaderId(
                        context.getCompanyId(),
                        headerId
                )) {
            issueLinks = stream
                    .filter(link -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE,
                            link.getStatus()
                    ))
                    .toList();
        }
        Set<Long> executionIds = issueLinks.stream()
                .map(WmsPickingIssueLink::getPickingExecutionId)
                .collect(Collectors.toSet());
        if (executionIds.isEmpty()) {
            return;
        }

        Map<Long, WmsPickingExecution> executionById;
        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                .streamAllByCompanyIdAndIdIn(context.getCompanyId(), executionIds)) {
            executionById = stream.collect(Collectors.toMap(
                    WmsPickingExecution::getId,
                    Function.identity()
            ));
        }
        if (!executionById.keySet().containsAll(executionIds)) {
            throw new BusinessException(
                    ValidationCode.wms_fulfillment_validate_invalid_state
            );
        }

        Map<Long, BigDecimal> issuedByExecution;
        try (Stream<WmsPickingIssueLink> stream = pickingIssueLinkRepo
                .streamAllByCompanyIdAndPickingExecutionIdIn(
                        context.getCompanyId(),
                        executionIds
                )) {
            issuedByExecution = stream
                    .filter(link -> Objects.equals(
                            ApplicationConstants.STATUS_ACTIVE,
                            link.getStatus()
                    ))
                    .collect(Collectors.groupingBy(
                            WmsPickingIssueLink::getPickingExecutionId,
                            Collectors.reducing(
                                    BigDecimal.ZERO,
                                    link -> MapUtils.safe(link.getQuantity()),
                                    BigDecimal::add
                            )
                    ));
        }
        executionById.values().forEach(execution -> {
            BigDecimal issued = issuedByExecution.getOrDefault(
                    execution.getId(),
                    BigDecimal.ZERO
            );
            if (issued.compareTo(
                    MapUtils.safe(execution.getQuantity())
                            .add(ApplicationConstants.EPSILON)
            ) > 0) {
                throw new BusinessException(
                        ValidationCode.wms_fulfillment_validate_exceed_remaining
                );
            }
            execution.setIssuedQuantity(issued);
            execution.setState(issued.compareTo(
                    MapUtils.safe(execution.getQuantity())
                            .subtract(ApplicationConstants.EPSILON)
            ) >= 0
                    ? ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                    : ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name());
            execution.setUpdateBy(context.getRequester());
            execution.setModifiedDate(context.getRequestTime());
        });
        pickingExecutionRepo.saveAll(executionById.values());
        updatePickingExecutionCodeStates(context, executionById);

        Set<Long> taskLineIds = executionById.values().stream()
                .map(WmsPickingExecution::getTaskLineId)
                .collect(Collectors.toSet());
        List<WmsRequestFulfillment> pickingFulfillments;
        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndTaskLineIdIn(
                        context.getCompanyId(),
                        taskLineIds
                )) {
            pickingFulfillments = stream
                    .filter(fulfillment -> ApplicationConstants.WmsTaskType.PICKING.getCode()
                            .equals(fulfillment.getDocumentType()))
                    .toList();
        }
        List<WmsPickingExecution> taskLineExecutions;
        try (Stream<WmsPickingExecution> stream = pickingExecutionRepo
                .streamAllByCompanyIdAndTaskLineIdIn(
                        context.getCompanyId(),
                        taskLineIds
                )) {
            taskLineExecutions = stream.toList();
        }
        Map<Long, BigDecimal> issuedByTaskLine = taskLineExecutions.stream()
                .collect(Collectors.groupingBy(
                        WmsPickingExecution::getTaskLineId,
                        Collectors.reducing(
                                BigDecimal.ZERO,
                                execution -> MapUtils.safe(execution.getIssuedQuantity()),
                                BigDecimal::add
                        )
                ));
        pickingFulfillments.forEach(fulfillment -> {
            BigDecimal issued = issuedByTaskLine.getOrDefault(
                    fulfillment.getTaskLineId(),
                    BigDecimal.ZERO
            );
            fulfillment.setIssuedQuantity(issued);
            fulfillment.setState(issued.compareTo(
                    MapUtils.safe(fulfillment.getClaimedQuantity())
                            .subtract(ApplicationConstants.EPSILON)
            ) >= 0
                    ? ApplicationConstants.WmsFulfillmentState.ISSUED.name()
                    : ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name());
        });
        fulfillmentRepo.saveAll(pickingFulfillments);
    }

    private void updatePickingExecutionCodeStates(
            RequestContext context,
            Map<Long, WmsPickingExecution> executionById
    ) {
        if (executionById.isEmpty()) {
            return;
        }
        List<WmsPickingExecutionCode> codes;
        try (Stream<WmsPickingExecutionCode> stream = pickingExecutionCodeRepo
                .streamAllByCompanyIdAndExecutionIdIn(
                        context.getCompanyId(),
                        executionById.keySet()
                )) {
            codes = stream.toList();
        }
        codes.forEach(code -> {
            WmsPickingExecution execution = executionById.get(code.getExecutionId());
            if (execution == null) {
                return;
            }
            code.setState(execution.getState());
            code.setUpdateBy(context.getRequester());
            code.setModifiedDate(context.getRequestTime() != null
                    ? context.getRequestTime()
                    : Instant.now());
        });
        pickingExecutionCodeRepo.saveAll(codes);
    }

    private WmsRequestLine validateOutboundReference(
            InvTransaction transaction,
            Long requestLineId,
            Map<Long, WmsRequestLine> requestLineMap,
            Map<Long, WmsRequestHeader> requestHeaderMap
    ) {
        if (requestLineId == null) {
            throw new BusinessException(ValidationCode.inv_header_validate_request_claim_not_found);
        }

        WmsRequestLine requestLine = Optional.ofNullable(requestLineMap.get(requestLineId))
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.inv_header_validate_request_claim_not_found
                ));

        WmsRequestHeader requestHeader = Optional.ofNullable(
                        requestHeaderMap.get(requestLine.getHeaderId())
                )
                .orElseThrow(() -> new BusinessException(
                        ValidationCode.inv_header_validate_request_claim_not_found
                ));

        boolean validRequest = ApplicationConstants.WmsRequestType.REQ_GI.getCode()
                .equalsIgnoreCase(requestHeader.getType())
                && Objects.equals(requestHeader.getStatus(), ApplicationConstants.STATUS_APPROVED)
                && ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode()
                .equals(requestHeader.getState());

        if (!validRequest) {
            throw new BusinessException(ValidationCode.wms_fulfillment_validate_invalid_state);
        }

        boolean validDimension = Objects.equals(transaction.getItemId(), requestLine.getItemId())
                && Objects.equals(transaction.getSiteId(), requestLine.getSiteId())
                && Objects.equals(transaction.getWarehouseId(), requestLine.getWarehouseId())
                && (requestLine.getLocationId() == null
                || Objects.equals(transaction.getLocationId(), requestLine.getLocationId()))
                && (requestLine.getLotId() == null
                || Objects.equals(transaction.getLotId(), requestLine.getLotId()));

        if (!validDimension) {
            throw new BusinessException(ValidationCode.item_warehouse_allocation_validate_invalid_parent);
        }

        return requestLine;
    }

    private void claimParentAllocation(
            ItemWarehouseAllocation parent,
            BigDecimal claimedQuantity
    ) {
        parent.setRemainingQuantity(
                MapUtils.safe(parent.getRemainingQuantity()).subtract(claimedQuantity)
        );

        parent.setExecutedQuantity(
                MapUtils.safe(parent.getExecutedQuantity()).add(claimedQuantity)
        );

        updateAllocationState(parent);
    }

    private boolean isActiveFulfillment(WmsRequestFulfillment fulfillment) {
        return Set.of(
                ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                ApplicationConstants.WmsFulfillmentState.PICKED.name(),
                ApplicationConstants.WmsFulfillmentState.PARTIALLY_ISSUED.name(),
                ApplicationConstants.WmsFulfillmentState.ISSUED.name()
        ).contains(fulfillment.getState());
    }

    private List<WmsRequestFulfillment> loadFulfillmentsByInvHeader(
            RequestContext context,
            Long headerId
    ) {
        try (Stream<WmsRequestFulfillment> stream = fulfillmentRepo
                .streamAllByCompanyIdAndInvHeaderId(
                        context.getCompanyId(),
                        headerId
                )) {
            return stream.toList();
        }
    }

    private boolean isCancellableFulfillment(WmsRequestFulfillment fulfillment) {
        return Set.of(
                ApplicationConstants.WmsFulfillmentState.CLAIMED.name(),
                ApplicationConstants.WmsFulfillmentState.PICKING.name(),
                ApplicationConstants.WmsFulfillmentState.PICKED.name()
        ).contains(fulfillment.getState());
    }

    private void updateRequestCompletionState(
            WmsRequestHeader header,
            BigDecimal requestedQuantity,
            BigDecimal issuedQuantity
    ) {
        boolean completed = issuedQuantity.compareTo(
                requestedQuantity.subtract(ApplicationConstants.EPSILON)
        ) >= 0;

        header.setState(completed
                ? ApplicationConstants.WmsRequestState.COMPLETED.getCode()
                : ApplicationConstants.WmsRequestState.IN_PROGRESS.getCode());
    }

    /**
     * Tái kiểm master và tồn đúng cấp kho dưới các khóa bucket do AllocationCommandService giữ.
     * Query tồn/giữ theo batch trước vòng tính; chỉ ghi allocation và bucket sau khi mọi dòng hợp lệ.
     * Không cho retry/source trùng tạo thêm giữ; SO phải đối soát kết quả cũ trước khi gửi lại.
     */
    @Transactional
    public void processSO(RequestContext context, List<BaseTransactionDTO> DTOs) {
        if (ObjectUtils.isEmpty(DTOs)) {
            return;
        }
        Long cid = context.getCompanyId();
        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> siteIds = new HashSet<>();
        Set<Long> warehouseIds = new HashSet<>();
        Set<Long> sourceIds = new HashSet<>();
        for (BaseTransactionDTO row : DTOs) {
            itemCodes.add(row.getItemCode());
            siteCodes.add(row.getSiteCode());
            warehouseCodes.add(row.getWarehouseCode());
            itemIds.add(row.getItemId());
            siteIds.add(row.getSiteId());
            warehouseIds.add(row.getWarehouseId());
            if (row.getId() != null) {
                sourceIds.add(row.getId());
            }
        }
        Map<Long, ItemWarehouseAllocation> previous = new HashMap<>();
        if (!sourceIds.isEmpty()) {
            try (Stream<ItemWarehouseAllocation> stream = itemWarehouseAllocationRepo.findData(cid, Set.of(-1L),
                    sourceIds, ApplicationConstants.AllocationType.SO.getValue(),
                    Set.of(AllocationState.CANCELLED.name()))) {
                stream.filter(row -> Objects.equals(row.getStatus(), ApplicationConstants.STATUS_ACTIVE))
                        .forEach(row -> {
                            previous.putIfAbsent(row.getTransactionId(), row);
                            siteIds.add(row.getSiteId());
                            warehouseIds.add(row.getWarehouseId());
                        });
            }
        }
        Map<Long, ItemDTO> catalog = mdItemExchangeService.loadMdItemsWithExchanges(context, itemIds);
        Map<Long, SiteDTO> siteMap = mdCatalog.sitesByIds(context, siteIds);
        Map<Long, WarehouseDTO> warehouseMap = mdCatalog.warehousesByIds(context, warehouseIds);
        Map<String, ItemWarehouse> stockMap = itemWarehouseService.getItemWarehouseByCodesMap(
                cid, itemCodes, warehouseCodes, siteCodes);
        Set<Long> seen = new HashSet<>();
        List<ItemWarehouseAllocation> changes = new ArrayList<>();
        for (BaseTransactionDTO row : DTOs) {
            ItemDTO item = catalog.get(row.getItemId());
            SiteDTO site = siteMap.get(row.getSiteId());
            WarehouseDTO warehouse = warehouseMap.get(row.getWarehouseId());
            SoReservationRules.validate(row, item, site, warehouse);
            ItemWarehouseAllocation existing = previous.get(row.getId());
            if (existing != null || !seen.add(row.getId())) {
                SiteDTO heldSite = existing == null ? site : siteMap.get(existing.getSiteId());
                WarehouseDTO heldWarehouse = existing == null ? warehouse : warehouseMap.get(existing.getWarehouseId());
                throw new BusinessException(ValidationCode.so_reservation_duplicate,
                        row.getHeaderCode(), row.getCode(), item.getCode(), item.getName(),
                        heldSite == null ? "—" : heldSite.getCode(),
                        heldWarehouse == null ? "—" : heldWarehouse.getCode(),
                        existing == null ? row.getQuantity() : existing.getReservedQuantity(),
                        existing == null ? row.getQuantity() : existing.getRemainingQuantity(),
                        existing == null ? AllocationState.HOLD.name() : existing.getState());
            }
            String key = itemWarehouseService.buildItemWarehouseKey(item.getUnit(), item.getId(),
                    row.getSiteId(), row.getWarehouseId(), null);
            ItemWarehouse stock = stockMap.get(key);
            if (stock == null || !Objects.equals(stock.getItemId(), item.getId())
                    || !Objects.equals(stock.getSiteId(), site.getId())
                    || !Objects.equals(stock.getWarehouseId(), warehouse.getId()) || stock.getLocationId() != null
                    || !Objects.equals(stock.getUnit(), item.getUnit())
                    || !Objects.equals(stock.getStatus(), ApplicationConstants.STATUS_ACTIVE)) {
                throw new BusinessException(ValidationCode.so_reservation_stock_missing,
                        row.getHeaderCode(), row.getCode(), item.getCode(), item.getName(),
                        site.getCode(), site.getName(),
                        warehouse.getCode(), warehouse.getName(), item.getUnit(), row.getQuantity(), row.getUnit());
            }
            BigDecimal held = MapUtils.safe(stock.getAllocatedSo()).add(MapUtils.safe(stock.getAllocatedGi()))
                    .add(MapUtils.safe(stock.getAllocatedTransfer()));
            if (MapUtils.safe(stock.getAllocatedSo()).signum() < 0
                    || MapUtils.safe(stock.getAllocatedGi()).signum() < 0
                    || MapUtils.safe(stock.getAllocatedTransfer()).signum() < 0
                    || held.compareTo(MapUtils.safe(stock.getAllocated())) != 0
                    || MapUtils.safe(stock.getOnHand()).subtract(held)
                            .compareTo(MapUtils.safe(stock.getAvailable())) != 0) {
                throw new BusinessException(ValidationCode.so_reservation_balance_invalid,
                        row.getHeaderCode(), row.getCode(), item.getCode(), item.getName(), site.getCode(),
                        warehouse.getCode(), stock.getOnHand(), stock.getAllocatedSo(), stock.getAllocatedGi(),
                        stock.getAllocatedTransfer(), stock.getAllocated(), stock.getAvailable());
            }
            BigDecimal quantity;
            try {
                quantity = convertToBase(context, row.getQuantity(), row.getUnit(), row.getItemCode(), item);
            } catch (BusinessException exception) {
                BusinessException failure = new BusinessException(ValidationCode.so_reservation_unit_invalid,
                        row.getHeaderCode(), row.getCode(), item.getCode(), item.getName(), row.getQuantity(),
                        row.getUnit(), item.getUnit());
                failure.initCause(exception);
                throw failure;
            }
            if (quantity == null || quantity.signum() <= 0) {
                throw new BusinessException(ValidationCode.so_reservation_unit_invalid,
                        row.getHeaderCode(), row.getCode(), item.getCode(), item.getName(), row.getQuantity(),
                        row.getUnit(), item.getUnit());
            }
            if (MapUtils.safe(stock.getAvailable()).compareTo(quantity) < 0
                    || MapUtils.safe(stock.getOnHand()).compareTo(quantity) < 0) {
                throw new BusinessException(ValidationCode.so_reservation_stock_insufficient,
                        row.getHeaderCode(), row.getCode(), item.getCode(), item.getName(),
                        site.getCode(), site.getName(),
                        warehouse.getCode(), warehouse.getName(), MapUtils.safe(stock.getOnHand()),
                        MapUtils.safe(stock.getAllocated()), MapUtils.safe(stock.getAvailable()),
                        quantity, item.getUnit());
            }
            changes.add(ItemWarehouseAllocation.ofSO(context, stock, row, quantity));
            updateWarehouseAllocation(stock, ApplicationConstants.AllocationType.SO, quantity);
        }
        itemWarehouseAllocationRepo.saveAll(changes);
        itemWarehouseRepo.saveAll(stockMap.values());
    }

    @Transactional
    public void processCancelSO(
            RequestContext context,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) {
            return;
        }

        Long cid = context.getCompanyId();

        Set<Long> transactionIds = new HashSet<>();
        Set<Long> headerIds = new HashSet<>();
        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();

        for (BaseTransactionDTO so : DTOs) {
            headerIds.add(so.getHeaderId());
            transactionIds.add(so.getId());
            itemCodes.add(so.getItemCode());
            siteCodes.add(so.getSiteCode());
            warehouseCodes.add(so.getWarehouseCode());
        }

        if (ObjectUtils.isEmpty(transactionIds)) {
            return;
        }

        List<ItemWarehouseAllocation> allocations =
                itemWarehouseAllocationRepo.findData(
                        cid,
                        headerIds,
                        transactionIds,
                        ApplicationConstants.AllocationType.SO.getValue(),
                        Set.of(AllocationState.CANCELLED.name())
                ).toList();

        if (ObjectUtils.isEmpty(allocations)) {
            return;
        }

        Map<String, ItemWarehouse> itemWarehouseMap =
                itemWarehouseService.getItemWarehouseByCodesMap(cid, itemCodes, warehouseCodes, siteCodes);

        for (ItemWarehouseAllocation allocation : allocations) {
            String key = itemWarehouseService.buildItemWarehouseKey(
                    allocation.getItemId(),
                    allocation.getWarehouseId(),
                    allocation.getLocationId(),
                    allocation.getSiteId()
            );

            ItemWarehouse itemWarehouse = itemWarehouseMap.get(key);

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
            }

            // Case 8: Khi SO đã bị kéo 1 phần sang DO (remaining < reserved)
            // Chỉ giải phóng phần remainingQuantity còn lại về kho; phần đã chuyển sang DO (executed) vẫn do DO giữ
            BigDecimal remaining = MapUtils.safe(allocation.getRemainingQuantity());

            if (remaining.signum() > 0) {
                cancelWarehouseAllocation(
                        itemWarehouse,
                        ApplicationConstants.AllocationType.SO,
                        remaining
                );
            }

            // Update trang thai
            allocation.setRemainingQuantity(BigDecimal.ZERO);
            allocation.updateStateCanceled(context);
        }

        itemWarehouseRepo.saveAll(itemWarehouseMap.values());

        // Neu he thong cua ban can luu audit thi nen doi status thay vi delete cung
        itemWarehouseAllocationRepo.saveAll(allocations);
    }

    @Transactional
    public void processDO(
            RequestContext context,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) return;

        Long cid = context.getCompanyId();

        Set<Long> refTransactionIds = DTOs.stream()
                .map(BaseTransactionDTO::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouseAllocation> soAllocationMap = getAllocationByMap(context, refTransactionIds);

        Set<Long> itemIds = new HashSet<>();
        Set<String> itemCodes = new HashSet<>();
        Set<String> siteCodes = new HashSet<>();
        Set<String> warehouseCodes = new HashSet<>();

        for (BaseTransactionDTO dto : DTOs) {
            if (dto.getItemId() != null) itemIds.add(dto.getItemId());
            if (dto.getItemCode() != null) itemCodes.add(dto.getItemCode());
            if (dto.getSiteCode() != null) siteCodes.add(dto.getSiteCode());
            if (dto.getWarehouseCode() != null) warehouseCodes.add(dto.getWarehouseCode());
        }

        if (!soAllocationMap.isEmpty()) {
            for (ItemWarehouseAllocation so : soAllocationMap.values()) {
                itemIds.add(so.getItemId());
            }
        }

        Map<Long, ItemDTO> items = mdItemExchangeService.loadMdItemsWithExchanges(context, itemIds);
        Map<String, ItemWarehouse> stockMap = itemWarehouseService.getItemWarehouseByCodesMap(
                cid, itemCodes, warehouseCodes, siteCodes);

        List<ItemWarehouseAllocation> newAllocations = new ArrayList<>();
        List<ItemWarehouseAllocation> updatedSoAllocations = new ArrayList<>();
        Set<ItemWarehouse> updatedStocks = new HashSet<>();

        for (BaseTransactionDTO dto : DTOs) {
            ItemWarehouseAllocation so = dto.getRefId() != null ? soAllocationMap.get(dto.getRefId()) : null;

            if (so != null) {
                // Nhánh 1: Kế thừa giữ hàng từ SO (Case 4, Case 6, dòng SO-A của Case 5)
                ItemDTO item = items.get(so.getItemId());
                if (item == null || !Objects.equals(item.getCode(), dto.getItemCode())
                        || !Objects.equals(so.getSiteId(), dto.getSiteId())
                        || !Objects.equals(so.getWarehouseId(), dto.getWarehouseId())
                        || !Objects.equals(so.getLocationId(), dto.getLocationId())) {
                    throw new BusinessException(ValidationCode.item_warehouse_allocation_validate_not_found);
                }
                // Allocation SO và DO đều giữ đơn vị gốc, không trừ trực tiếp đơn vị giao hàng vào lượng giữ.
                BigDecimal qty = mdItemExchangeService.convertQuantity(item.getId(), dto.getUnit(), item.getUnit(),
                        dto.getQuantity(), item);
                BigDecimal remaining = MapUtils.safe(so.getRemainingQuantity());

                if (qty.compareTo(remaining.add(ApplicationConstants.EPSILON)) > 0) {
                    String itemCode = dto.getItemCode();
                    String itemName = dto.getItemName();
                    throw new BusinessException(
                            ValidationCode.item_warehouse_allocation_validate_not_enough_detail,
                            itemCode, itemName, remaining, qty
                    );
                }

                // consume SO
                so.setRemainingQuantity(remaining.subtract(qty));
                so.setExecutedQuantity(MapUtils.safe(so.getExecutedQuantity()).add(qty));

                updateAllocationState(so);

                updatedSoAllocations.add(so);

                newAllocations.add(ItemWarehouseAllocation.ofDO(context, so, dto, qty));
            } else {
                // Nhánh 2: DO tự tích giữ hoặc dòng SO không giữ (Case 2, dòng SO-B của Case 5 Gom đơn)
                ItemDTO item = items.get(dto.getItemId());
                if (item == null) {
                    throw new BusinessException(ValidationCode.item_warehouse_allocation_validate_not_found);
                }

                String key = itemWarehouseService.buildItemWarehouseKey(item.getUnit(), item.getId(),
                        dto.getSiteId(), dto.getWarehouseId(), dto.getLocationId());
                ItemWarehouse stock = stockMap.get(key);
                if (stock == null || !Objects.equals(stock.getStatus(), ApplicationConstants.STATUS_ACTIVE)) {
                    throw new BusinessException(ValidationCode.so_reservation_stock_missing,
                            dto.getHeaderCode(), dto.getCode(), item.getCode(), item.getName(),
                            dto.getSiteCode(), dto.getSiteName(),
                            dto.getWarehouseCode(), dto.getWarehouseName(), item.getUnit(), dto.getQuantity(), dto.getUnit());
                }

                BigDecimal qty = mdItemExchangeService.convertQuantity(item.getId(), dto.getUnit(), item.getUnit(),
                        dto.getQuantity(), item);

                if (MapUtils.safe(stock.getAvailable()).compareTo(qty) < 0
                        || MapUtils.safe(stock.getOnHand()).compareTo(qty) < 0) {
                    throw new BusinessException(ValidationCode.so_reservation_stock_insufficient,
                            dto.getHeaderCode(), dto.getCode(), item.getCode(), item.getName(),
                            dto.getSiteCode(), dto.getSiteName(),
                            dto.getWarehouseCode(), dto.getWarehouseName(), MapUtils.safe(stock.getOnHand()),
                            MapUtils.safe(stock.getAllocated()), MapUtils.safe(stock.getAvailable()),
                            qty, item.getUnit());
                }

                updateWarehouseAllocation(stock, ApplicationConstants.AllocationType.DO, qty);
                updatedStocks.add(stock);

                newAllocations.add(ItemWarehouseAllocation.ofDO(context, stock, dto, qty));
            }
        }

        if (ObjectUtils.isNotEmpty(updatedSoAllocations)) {
            itemWarehouseAllocationRepo.saveAll(updatedSoAllocations);
        }
        if (ObjectUtils.isNotEmpty(newAllocations)) {
            itemWarehouseAllocationRepo.saveAll(newAllocations);
        }
        if (ObjectUtils.isNotEmpty(updatedStocks)) {
            itemWarehouseRepo.saveAll(updatedStocks);
        }
    }

    @Transactional
    public void processCancelDO(
            RequestContext context,
            List<BaseTransactionDTO> DTOs
    ) {
        if (ObjectUtils.isEmpty(DTOs)) return;

        Long cid = context.getCompanyId();

        Set<Long> doTransactionIds = DTOs.stream()
                .map(BaseTransactionDTO::getId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        if (ObjectUtils.isEmpty(doTransactionIds)) {
            return;
        }

        List<ItemWarehouseAllocation> doAllocations = itemWarehouseAllocationRepo
                .findData(
                        cid,
                        Set.of(-1L),
                        doTransactionIds,
                        ApplicationConstants.AllocationType.DO.getValue(),
                        Set.of(AllocationState.CANCELLED.name())
                ).toList();

        if (ObjectUtils.isEmpty(doAllocations)) {
            return;
        }

        // DO đã cấp giữ cho GI phải hủy GI trước, kể cả parent DO đã RELEASED.
        if (doAllocations.stream().anyMatch(row -> MapUtils.safe(row.getExecutedQuantity()).signum() > 0)) {
            throw new BusinessException(ValidationCode.item_warehouse_allocation_validate_not_enough_detail);
        }

        Set<Long> soAllocationIds = doAllocations.stream()
                .map(ItemWarehouseAllocation::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouseAllocation> soAllocationMap = soAllocationIds.isEmpty()
                ? Map.of()
                : itemWarehouseAllocationRepo.findByCompanyIdAndIdIn(cid, soAllocationIds)
                        .collect(Collectors.toMap(ItemWarehouseAllocation::getId, Function.identity()));

        Set<Long> warehouseStockIds = doAllocations.stream()
                .filter(d -> d.getRefId() == null || !soAllocationMap.containsKey(d.getRefId()))
                .map(ItemWarehouseAllocation::getItemWarehouseId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouse> itemWarehouseMap = warehouseStockIds.isEmpty()
                ? Map.of()
                : itemWarehouseService.getItemWarehouseByMap(context, warehouseStockIds);

        List<ItemWarehouseAllocation> updatedSoAllocations = new ArrayList<>();
        List<ItemWarehouseAllocation> updatedDoAllocations = new ArrayList<>();
        Set<ItemWarehouse> updatedStocks = new HashSet<>();

        for (ItemWarehouseAllocation doAllocation : doAllocations) {
            BigDecimal remainingToCancel = MapUtils.safe(doAllocation.getRemainingQuantity());
            if (remainingToCancel.signum() <= 0) {
                // Đã bàn giao/xuất hết, không còn lượng giữ dở dang nào cần hoàn trả
                doAllocation.updateStateCanceled(context);
                updatedDoAllocations.add(doAllocation);
                continue;
            }

            if (doAllocation.getRefId() != null && soAllocationMap.containsKey(doAllocation.getRefId())) {
                // Nhánh 7A / Case 11: Hoàn trả lại giữ hàng cho SO gốc theo lượng remainingToCancel còn lại
                ItemWarehouseAllocation soAllocation = soAllocationMap.get(doAllocation.getRefId());

                BigDecimal executed = MapUtils.safe(soAllocation.getExecutedQuantity());
                BigDecimal remaining = MapUtils.safe(soAllocation.getRemainingQuantity());

                BigDecimal returnQty = remainingToCancel.min(executed);
                soAllocation.setExecutedQuantity(executed.subtract(returnQty));
                soAllocation.setRemainingQuantity(remaining.add(returnQty));

                updateAllocationState(soAllocation);

                updatedSoAllocations.add(soAllocation);
            } else {
                // Nhánh 7B / Case 11: DO tự giữ (hoặc dòng SO không giữ) -> Hoàn trả thẳng về tồn tự do của Kho (available)
                ItemWarehouse stock = itemWarehouseMap.get(doAllocation.getItemWarehouseId());
                if (stock != null) {
                    cancelWarehouseAllocation(stock, ApplicationConstants.AllocationType.DO, remainingToCancel);
                    updatedStocks.add(stock);
                }
            }

            // Update dữ liệu
            doAllocation.setRemainingQuantity(BigDecimal.ZERO);
            doAllocation.updateStateCanceled(context);
            updatedDoAllocations.add(doAllocation);
        }

        if (ObjectUtils.isNotEmpty(updatedSoAllocations)) {
            itemWarehouseAllocationRepo.saveAll(updatedSoAllocations);
        }

        if (ObjectUtils.isNotEmpty(updatedDoAllocations)) {
            itemWarehouseAllocationRepo.saveAll(updatedDoAllocations);
        }

        if (ObjectUtils.isNotEmpty(updatedStocks)) {
            itemWarehouseRepo.saveAll(updatedStocks);
        }
    }

    @Transactional
    public void cancelAllocation(RequestContext context, Long headerId) {
        List<ItemWarehouseAllocation> allocations = getAllocations(context, headerId);
        if (allocations.isEmpty()) return;

        Set<Long> warehouseIds = allocations.stream()
                .map(ItemWarehouseAllocation::getItemWarehouseId)
                .collect(Collectors.toSet());

        Map<Long, ItemWarehouse> itemWarehouseMap = itemWarehouseService.getItemWarehouseByMap(context, warehouseIds);
        Set<Long> parentIds = allocations.stream().map(ItemWarehouseAllocation::getRefId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Map<Long, ItemWarehouseAllocation> reservationParents = new HashMap<>();
        if (!parentIds.isEmpty()) {
            try (Stream<ItemWarehouseAllocation> stream = itemWarehouseAllocationRepo
                    .findByCompanyIdAndIdIn(context.getCompanyId(), parentIds)) {
                // Parent SO cho luồng mới; chỉ hoàn parent DO nếu đó là claim lịch sử đã tồn tại.
                stream.filter(parent -> ApplicationConstants.AllocationType.SO.getValue().equals(parent.getType())
                                || ApplicationConstants.AllocationType.DO.getValue().equals(parent.getType()))
                        .forEach(parent -> reservationParents.put(parent.getId(), parent));
            }
        }

        for (ItemWarehouseAllocation allocation : allocations) {
            BigDecimal remaining = MapUtils.safe(allocation.getRemainingQuantity());

            // Da dung het ---> Khong hoan lai
            if (isZero(remaining)) {
                continue;
            }

            ItemWarehouse itemWarehouse = itemWarehouseMap.get(allocation.getItemWarehouseId());

            if (ObjectUtils.isEmpty(itemWarehouse)) {
                throw new BusinessException(ValidationCode.item_warehouse_validate_not_found);
            }

            // Chi hoan phan chua dung
            updateWarehouseAllocation(
                    itemWarehouse,
                    ApplicationConstants.AllocationType.fromValue(allocation.getType()),
                    remaining.negate()
            );

            allocation.updateStateCanceled(context);
            if (allocation.getRefId() != null) {
                ItemWarehouseAllocation parent = reservationParents.get(allocation.getRefId());
                if (parent == null || AllocationState.CANCELLED.name().equals(parent.getState())
                        || !Objects.equals(parent.getItemWarehouseId(), itemWarehouse.getId())
                        || MapUtils.safe(parent.getExecutedQuantity()).compareTo(remaining) < 0) {
                    throw new BusinessException(ValidationCode.gi_so_hold_duplicate);
                }
                // Hủy GI trả phần chưa tiêu thụ về đúng SO đã cấp giữ (hoặc parent DO lịch sử).
                // Không nhả phần giữ của SO ra available chung cho đơn khác.
                // Cả parent/child được gom saveAll sau vòng lặp để lỗi một dòng rollback toàn bộ việc hoàn giữ.
                parent.setRemainingQuantity(MapUtils.safe(parent.getRemainingQuantity()).add(remaining));
                parent.setExecutedQuantity(MapUtils.safe(parent.getExecutedQuantity()).subtract(remaining));
                updateAllocationState(parent);
                updateWarehouseAllocation(itemWarehouse, ApplicationConstants.AllocationType.SO, remaining);
            }
        }

        itemWarehouseAllocationRepo.saveAll(allocations);
        if (!reservationParents.isEmpty()) {
            itemWarehouseAllocationRepo.saveAll(reservationParents.values());
        }
        itemWarehouseRepo.saveAll(itemWarehouseMap.values());
    }

    private void processLotAndCostForTransaction(
            RequestContext context,
            AllocationData data,
            InvTransaction tran
    ) {
        ItemDTO item = data.itemDTOMap().get(tran.getItemId());
        if (item == null) return;

        List<LotTransaction> lotTrans = data.lotTransactionGroupMap().get(tran.getId());

        if (ObjectUtils.isEmpty(lotTrans)) return;

        String pricingMethod = Optional.ofNullable(tran.getPricingMethod())
                .orElse(item.getPricingMethod());
        boolean isLotMethod = ApplicationConstants.PricingMethod.isSpecificLotSelection(pricingMethod);
        boolean manualSpecificCost = ApplicationConstants.PricingMethod.isManualSpecificCost(pricingMethod);

        BigDecimal manualCost = MapUtils.safe(tran.getUnitCost());

        BigDecimal avgCost = resolveAvgCost(data, tran);

        if (isLotMethod) {
            validateLotTransaction(data, lotTrans);
            if (manualSpecificCost && manualCost.compareTo(BigDecimal.ZERO) > 0) {
                lotTrans.forEach(lot -> {
                    lot.setUnitCost(manualCost);
                });
            }
        } else {
            adjustLotTransaction(context, data, tran, lotTrans, avgCost);
        }

        // Update total amount
        if (manualSpecificCost && manualCost.compareTo(BigDecimal.ZERO) <= 0) {
            updateTransactionCostFromLotSnapshots(tran, lotTrans);
        } else {
            updateTransactionCost(data, tran, manualSpecificCost ? manualCost : avgCost);
        }
        if (manualSpecificCost) {
            BigDecimal inventoryAmount = lotTrans.stream()
                    .map(lot -> MapUtils.safe(lot.getQuantity()).multiply(
                            Optional.ofNullable(lot.getUnitCostAtTime())
                                    .orElse(MapUtils.safe(lot.getUnitCost()))))
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            tran.setCostVarianceAmount(MapUtils.safe(tran.getTotalAmount()).subtract(inventoryAmount));
        }
    }

    private void adjustLotTransaction(
            RequestContext context,
            AllocationData data,
            InvTransaction tran,
            List<LotTransaction> lotTrans,
            BigDecimal avgCost
    ) {
        List<LotTransaction> newLotTransactions = new ArrayList<>();

        for (LotTransaction lt : lotTrans) {
            BigDecimal required = MapUtils.safe(lt.getQuantity());

            LotMasterDTO currentLot = data.lotMasterDTOMap().get(lt.getLotId());

            String key = lotService.buildLotGroupKey(lt);
            List<LotMasterDTO> candidateLots = data.lotMasterDTOGroupByMap().get(key);

            if (ObjectUtils.isEmpty(candidateLots)) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_found);
            }

            // FIFO
            candidateLots.sort(
                    Comparator.comparing(
                            LotMasterDTO::getCreateDate,
                            Comparator.nullsLast(Comparator.naturalOrder())
                    )
            );

            BigDecimal available = currentLot != null ? MapUtils.safe(currentLot.getAvailable()) : BigDecimal.ZERO;

            // CASE 1: lot null hoac da su dung het
            if (currentLot == null || available.compareTo(BigDecimal.ZERO) <= 0) {
                required = reassignLot(
                        context, candidateLots, lt,
                        required, newLotTransactions, avgCost
                );

                if (required.compareTo(BigDecimal.ZERO) > 0) {
                    throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity);
                }
            }
            // CASE 2: Lot du so luong
            else if (available.compareTo(required) >= 0) {
                consumeLot(currentLot, required);

                if (avgCost.compareTo(BigDecimal.ZERO) > 0) {
                    lt.setUnitCost(avgCost);
                }
            }
            // CASE 3: Lot khong du so luong ---> Split sang Lot khac
            else {
                lt.setQuantity(available);
                consumeLot(currentLot, available);

                if (avgCost.compareTo(BigDecimal.ZERO) > 0) {
                    lt.setUnitCost(avgCost);
                }

                BigDecimal remain = required.subtract(available);

                remain = allocateRemainToNewLot(
                        context, candidateLots, lt, newLotTransactions,
                        remain, currentLot.getId(), avgCost
                );

                if (remain.compareTo(BigDecimal.ZERO) > 0) {
                    throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity);
                }
            }
        }

        // Add du lieu moi
        data.lotTransactions().addAll(newLotTransactions);

        // Update lai Group
        List<LotTransaction> updated = data.lotTransactions().stream()
                .filter(x -> x.getInvTransactionId().equals(tran.getId()))
                .collect(Collectors.toList());

        data.lotTransactionGroupMap().put(tran.getId(), updated);
    }

    private BigDecimal reassignLot(
            RequestContext context,
            List<LotMasterDTO> lotDTOs,
            LotTransaction lt,
            BigDecimal required,
            List<LotTransaction> newLotTransactions,
            BigDecimal avgCost
    ) {
        boolean assigned = false;

        for (LotMasterDTO lot : lotDTOs) {
            BigDecimal available = MapUtils.safe(lot.getAvailable());
            if (available.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            BigDecimal used = required.min(available);

            if (!assigned) {
                lt.setLotId(lot.getId());
                lt.setQuantity(used);

                if (avgCost.compareTo(BigDecimal.ZERO) > 0) {
                    lt.setUnitCost(avgCost);
                }

                assigned = true;
            } else {
                LotTransaction cloneLT = LotTransaction.clone(context, lt);
                cloneLT.setLotId(lot.getId());
                cloneLT.setQuantity(used);

                if (avgCost.compareTo(BigDecimal.ZERO) > 0) {
                    cloneLT.setUnitCost(avgCost);
                }

                newLotTransactions.add(cloneLT);
            }

            consumeLot(lot, used);

            required = required.subtract(used);

            if (required.compareTo(BigDecimal.ZERO) <= 0) {
                return BigDecimal.ZERO;
            }
        }

        return required;
    }

    private void validateLotTransaction(
            AllocationData data,
            List<LotTransaction> lotTrans
    ) {
        for (LotTransaction lt : lotTrans) {
            LotMasterDTO lotDTO = data.lotMasterDTOMap().get(lt.getLotId());

            if (ObjectUtils.isEmpty(lotDTO)) {
                throw new BusinessException(ValidationCode.lot_master_validate_not_found);
            }

            BigDecimal qty = MapUtils.safe(lt.getQuantity());

            consumeLot(lotDTO, qty);
        }
    }

    private BigDecimal allocateRemainToNewLot(
            RequestContext context,
            List<LotMasterDTO> lotDTOs,
            LotTransaction lt,
            List<LotTransaction> newLotTransactions,
            BigDecimal required,
            Long excludeLotId,
            BigDecimal avgCost
    ) {
        for (LotMasterDTO lotDTO : lotDTOs) {
            if (lotDTO.getId().equals(excludeLotId)) {
                continue;
            }

            BigDecimal available = MapUtils.safe(lotDTO.getAvailable());
            if (available.compareTo(BigDecimal.ZERO) <= 0) {
                continue;
            }

            BigDecimal used = required.min(available);

            LotTransaction cloneLT = LotTransaction.clone(context, lt);
            cloneLT.setLotId(lotDTO.getId());
            cloneLT.setQuantity(used);

            if (avgCost.compareTo(BigDecimal.ZERO) > 0) {
                cloneLT.setUnitCost(avgCost);
            }

            newLotTransactions.add(cloneLT);

            consumeLot(lotDTO, used);
            required = required.subtract(used);

            if (required.compareTo(BigDecimal.ZERO) <= 0) {
                return BigDecimal.ZERO;
            }
        }

        return required;
    }

    private BigDecimal resolveAvgCost(AllocationData data, InvTransaction tran) {
        ItemDTO item = data.itemDTOMap().get(tran.getItemId());

        if (item == null
                || !ApplicationConstants.PricingMethod.isAverage(item.getPricingMethod())) {
            return BigDecimal.ZERO;
        }

        String key = itemSiteService.buildKey(
                data.isCompany(),
                tran.getItemId(),
                tran.getSiteId()
        );

        ItemSite site = data.itemSiteMap().get(key);

        return site != null ? MapUtils.safe(site.getAverageCost()) : BigDecimal.ZERO;
    }

    private void updateTransactionCost(
            AllocationData data,
            InvTransaction tran,
            BigDecimal cost
    ) {
        if (cost.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }

        List<LotTransaction> lots = data.lotTransactionGroupMap().get(tran.getId());
        if (ObjectUtils.isEmpty(lots)) {
            return;
        }

        BigDecimal total = lots.stream()
                .map(x -> MapUtils.safe(x.getQuantity()).multiply(cost))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        tran.setUnitCost(cost);
        tran.setTotalAmount(total);
    }

    private void updateTransactionCostFromLotSnapshots(
            InvTransaction transaction,
            List<LotTransaction> lots
    ) {
        BigDecimal quantity = lots.stream()
                .map(lot -> MapUtils.safe(lot.getQuantity()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (quantity.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        BigDecimal amount = lots.stream()
                .map(lot -> MapUtils.safe(lot.getQuantity()).multiply(MapUtils.safe(lot.getUnitCost())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        transaction.setTotalAmount(amount);
        transaction.setUnitCost(amount.divide(quantity, MathContext.DECIMAL128));
    }

    private void consumeLot(LotMasterDTO lotDTO, BigDecimal qty) {
        BigDecimal available = MapUtils.safe(lotDTO.getAvailable());

        if (available.compareTo(qty) < 0) {
            throw new BusinessException(ValidationCode.lot_master_validate_not_enough_quantity);
        }

        lotDTO.setAvailable(available.subtract(qty));
    }

    private void updateWarehouseAllocation(
            ItemWarehouse w,
            ApplicationConstants.AllocationType type,
            BigDecimal qty
    ) {
        BigDecimal so = MapUtils.safe(w.getAllocatedSo());
        BigDecimal gi = MapUtils.safe(w.getAllocatedGi());
        BigDecimal transfer = MapUtils.safe(w.getAllocatedTransfer());
        BigDecimal onHand = MapUtils.safe(w.getOnHand());

        switch (type) {
            case SO, DO -> so = so.add(qty);
            case GI -> gi = gi.add(qty);
        }

        so = so.max(BigDecimal.ZERO);
        gi = gi.max(BigDecimal.ZERO);

        w.setAllocatedSo(so);
        w.setAllocatedGi(gi);

        BigDecimal allocated = so.add(gi).add(transfer);

        w.setAllocated(allocated);
        w.setAvailable(onHand.subtract(allocated));
    }

    private void cancelWarehouseAllocation(
            ItemWarehouse w,
            ApplicationConstants.AllocationType type,
            BigDecimal qty
    ) {
        BigDecimal so = MapUtils.safe(w.getAllocatedSo());
        BigDecimal gi = MapUtils.safe(w.getAllocatedGi());
        BigDecimal transfer = MapUtils.safe(w.getAllocatedTransfer());
        BigDecimal onHand = MapUtils.safe(w.getOnHand());

        switch (type) {
            case SO, DO -> so = so.subtract(qty);
            case GI -> gi = gi.subtract(qty);
        }

        so = so.max(BigDecimal.ZERO);
        gi = gi.max(BigDecimal.ZERO);

        w.setAllocatedSo(so);
        w.setAllocatedGi(gi);

        BigDecimal allocated = so.add(gi).add(transfer);

        w.setAllocated(allocated);
        w.setAvailable(onHand.subtract(allocated));
    }

    private void updateAllocationState(ItemWarehouseAllocation r) {
        BigDecimal reserved = Optional.ofNullable(r.getReservedQuantity()).orElse(BigDecimal.ZERO);
        BigDecimal executed = Optional.ofNullable(r.getExecutedQuantity()).orElse(BigDecimal.ZERO);
        BigDecimal remaining = Optional.ofNullable(r.getRemainingQuantity()).orElse(BigDecimal.ZERO);

        if (remaining.compareTo(ApplicationConstants.EPSILON.negate()) < 0
                || executed.subtract(reserved).compareTo(ApplicationConstants.EPSILON) > 0) {
            throw new BusinessException(
                    ValidationCode.item_warehouse_allocation_validate_not_enough
            );
        }

        // FULLY USED
        if (isZero(remaining)) {
            r.setState(AllocationState.RELEASED.name());
            return;
        }

        // NOT USED
        if (isZero(executed)) {
            r.setState(AllocationState.HOLD.name());
            return;
        }

        // PARTIAL
        r.setState(AllocationState.CONFIRMED.name());
    }

    private BigDecimal convertToBase(
            RequestContext context,
            BigDecimal quantity,
            String unit,
            String itemCode,
            ItemDTO itemDTO
    ) {
        if (ObjectUtils.isEmpty(itemDTO)) {
            throw new BusinessException(ValidationCode.item_validate_not_found);
        }

        String unitBase = itemDTO.getUnit();

        if (ObjectUtils.isEmpty(unitBase)) {
            throw new BusinessException(ValidationCode.item_validate_not_found_unit_base);
        }

        BigDecimal qty = Optional.ofNullable(quantity).orElse(BigDecimal.ZERO);

        if (Objects.equals(unitBase, unit)) {
            return qty;
        }

        return mdItemExchangeService.convertQuantity(itemDTO.getId(), unit, unitBase, qty, itemDTO);
    }

    public Map<Long, ItemWarehouseAllocationDTO> getAllocationDTOByMap(
            RequestContext context,
            Set<Long> transactionIds,
            String type
    ) {
        if (ObjectUtils.isEmpty(transactionIds)) {
            return Map.of();
        }

        try (Stream<ItemWarehouseAllocationDTO> s =
                     mdCatalog.readCatalogRows(context, itemWarehouseAllocationRepo.getItemWarehouseAllocationDTOsBy(
                             context.getCompanyId(),
                             transactionIds,
                             type,
                             Set.of(AllocationState.CANCELLED.name())
                     )).stream()) {

            return s.collect(Collectors.toMap(
                    ItemWarehouseAllocationDTO::getTransactionId,
                    Function.identity()
            ));
        }
    }

    public Map<Long, List<ItemWarehouseAllocationDTO>> getAllocationDTOGroupByMap(
            RequestContext context,
            Set<Long> transactionIds,
            String type
    ) {
        if (ObjectUtils.isEmpty(transactionIds)) {
            return Map.of();
        }

        try (Stream<ItemWarehouseAllocationDTO> stream =
                     mdCatalog.readCatalogRows(context, itemWarehouseAllocationRepo.getItemWarehouseAllocationDTOsBy(
                             context.getCompanyId(),
                             transactionIds,
                             type,
                             Set.of(AllocationState.CANCELLED.name())
                     )).stream()) {
            return stream.collect(Collectors.groupingBy(
                    ItemWarehouseAllocationDTO::getTransactionId
            ));
        }
    }

    public Map<Long, ItemWarehouseAllocationDTO> getAllocationDTOByMap(
            RequestContext context,
            Set<Long> ids
    ) {
        if (ObjectUtils.isEmpty(ids)) {
            return Map.of();
        }

        try (Stream<ItemWarehouseAllocationDTO> s =
                     mdCatalog.readCatalogRows(context, itemWarehouseAllocationRepo.getItemWarehouseAllocationDTOsByIDs(
                             context.getCompanyId(),
                             ids,
                             ApplicationConstants.Symbol.HASHTAG.getValue(),
                             Set.of(AllocationState.CANCELLED.name())
                     )).stream()) {

            return s.collect(Collectors.toMap(
                    ItemWarehouseAllocationDTO::getId,
                    Function.identity()
            ));
        }
    }

    private Map<Long, ItemWarehouseAllocation> getAllocationByMap(
            RequestContext context,
            Set<Long> transactionIds
    ) {
        if (ObjectUtils.isEmpty(transactionIds)) {
            return Map.of();
        }

        try (Stream<ItemWarehouseAllocation> s =
                     itemWarehouseAllocationRepo.findData(
                             context.getCompanyId(),
                             Set.of(-1L),
                             transactionIds,
                             ApplicationConstants.AllocationType.SO.getValue(),
                             Set.of(AllocationState.CANCELLED.name(), AllocationState.RELEASED.name())
                     )) {

            return s.collect(Collectors.toMap(
                    ItemWarehouseAllocation::getTransactionId,
                    Function.identity()
            ));
        }
    }

    public List<ItemWarehouseAllocation> getAllocations(RequestContext context, Long headerId) {
        try (Stream<ItemWarehouseAllocation> s =
                     itemWarehouseAllocationRepo.findByCompanyIdAndHeaderIdAndState(
                             context.getCompanyId(),
                             headerId,
                             AllocationState.HOLD.name()
                     )) {
            return s.toList();
        }
    }

}
