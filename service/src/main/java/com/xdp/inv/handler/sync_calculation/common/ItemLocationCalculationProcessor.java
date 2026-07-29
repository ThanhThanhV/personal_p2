package com.xdp.inv.handler.sync_calculation.common;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.inv.wms.operation.model.WmsTask;
import com.xdp.inv.wms.operation.model.WmsTaskLine;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Cập nhật tồn kho theo vị trí và lịch sử biến động vị trí.
 * Dữ liệu được tải theo lô trước khi tính toán; vòng lặp chỉ thao tác trên Map.
 */
@Component
@Slf4j
@RequiredArgsConstructor
public class ItemLocationCalculationProcessor {

    private final ItemLocationRepo itemLocationRepo;
    private final ItemLocationHistoryRepo itemLocationHistoryRepo;
    private final WarehouseLocationRepo warehouseLocationRepo;
    private final WarehouseRepo warehouseRepo;
    private final SiteRepo siteRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final LotTransactionRepo lotTransactionRepo;

    @Transactional
    public void processLocationStock(RequestContext context, InvHeaderDTO header, List<InvTransactionDTO> transactions, String command) {
        if (ObjectUtils.isEmpty(transactions) || header == null) {
            return;
        }

        Instant transDate = header.getDocumentDate() != null ? header.getDocumentDate() : Instant.now();
        List<ItemLocationHistory> historiesToSave = new ArrayList<>();
        Set<Long> siteIds = transactions.stream().filter(Objects::nonNull)
                .map(tx -> tx.getSiteId() != null ? tx.getSiteId() : 0L).collect(Collectors.toSet());
        Set<Long> warehouseIds = transactions.stream().filter(Objects::nonNull)
                .map(InvTransactionDTO::getWarehouseId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> locationIds = transactions.stream().filter(Objects::nonNull)
                .map(InvTransactionDTO::getLocationId).filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> itemIds = transactions.stream().filter(Objects::nonNull)
                .map(InvTransactionDTO::getItemId).filter(Objects::nonNull).collect(Collectors.toSet());
        Map<String, ItemLocation> stockByKey =
                siteIds.isEmpty() || warehouseIds.isEmpty() || locationIds.isEmpty() || itemIds.isEmpty()
                        ? new HashMap<>()
                        : itemLocationRepo.findAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                                context.getCompanyId(), siteIds, warehouseIds, locationIds, itemIds).stream()
                        .collect(Collectors.toMap(this::itemLocationKey, stock -> stock, (left, right) -> left, HashMap::new));
        Set<String> touchedStockKeys = new LinkedHashSet<>();
        Map<Long, List<LotTransaction>> lotTransactionReferences = loadLotTransactionReferences(
                context.getCompanyId(),
                transactions.stream()
                        .filter(Objects::nonNull)
                        .map(InvTransactionDTO::getId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet())
        );

        for (InvTransactionDTO tx : transactions) {
            if (tx == null || tx.getLocationId() == null || tx.getItemId() == null || tx.getWarehouseId() == null) {
                continue;
            }

            Long companyId = context.getCompanyId();
            Long siteId = tx.getSiteId() != null ? tx.getSiteId() : 0L;
            Long warehouseId = tx.getWarehouseId();
            Long locationId = tx.getLocationId();
            Long itemId = tx.getItemId();
            Long lotId = tx.getLotId();
            BigDecimal qty = tx.getQuantity() != null ? tx.getQuantity() : BigDecimal.ZERO;

            String stockKey = itemLocationKey(siteId, warehouseId, locationId, itemId, lotId);
            ItemLocation itemLoc = stockByKey.get(stockKey);

            if (itemLoc == null) {
                if ("DECREASE".equalsIgnoreCase(command)) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand);
                }
                itemLoc = ItemLocation.builder()
                        .id(SnowflakeId.getInstance().nextId())
                        .companyId(companyId)
                        .siteId(siteId)
                        .warehouseId(warehouseId)
                        .locationId(locationId)
                        .itemId(itemId)
                        .lotId(lotId)
                        .locationType(tx.getLocationType())
                        .unit(tx.getUnit())
                        .onHand(BigDecimal.ZERO)
                        .allocated(BigDecimal.ZERO)
                        .available(BigDecimal.ZERO)
                        .isNew(true)
                        .build();
            }

            BigDecimal currentOnHand = itemLoc.getOnHand() != null ? itemLoc.getOnHand() : BigDecimal.ZERO;
            BigDecimal currentAllocated = itemLoc.getAllocated() != null ? itemLoc.getAllocated() : BigDecimal.ZERO;

            if ("INCREASE".equalsIgnoreCase(command)) {
                itemLoc.setOnHand(currentOnHand.add(qty));
            } else if ("DECREASE".equalsIgnoreCase(command)) {
                if (currentOnHand.compareTo(qty) < 0) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand);
                }
                itemLoc.setOnHand(currentOnHand.subtract(qty));
            }
            itemLoc.setAvailable(itemLoc.getOnHand().subtract(currentAllocated));

            stockByKey.put(stockKey, itemLoc);
            touchedStockKeys.add(stockKey);

            ItemLocationHistory history = ItemLocationHistory.builder()
                    .itemLocationId(itemLoc.getId())
                    .companyId(companyId)
                    .siteId(siteId)
                    .warehouseId(warehouseId)
                    .locationId(locationId)
                    .itemId(itemId)
                    .lotId(lotId)
                    .invHeaderId(header.getId())
                    .invTransactionId(tx.getId())
                    .lotTransactionId(lotTransactionId(
                            lotTransactionReferences, tx.getId(), lotId, locationId
                    ))
                    .transType(header.getTransType())
                    .unit(tx.getUnit())
                    .transDate(transDate)
                    .quantity(qty)
                    .onHand(itemLoc.getOnHand())
                    .allocated(itemLoc.getAllocated())
                    .available(itemLoc.getAvailable())
                    .command(command)
                    .refHeaderCode(tx.getRefHeaderCode())
                    .refId(tx.getRefId())
                    .cancelled(false)
                    .isNew(true)
                    .build();

            historiesToSave.add(history);
        }

        if (!touchedStockKeys.isEmpty()) {
            itemLocationRepo.saveAll(touchedStockKeys.stream().map(stockByKey::get).toList());
        }
        if (!historiesToSave.isEmpty()) {
            itemLocationHistoryRepo.saveAll(historiesToSave);
            log.info("Saved {} location inventory history records for InvHeader code: {}", historiesToSave.size(), header.getCode());
        }
    }

    @Transactional
    public void processTaskLocationStock(RequestContext context, WmsTask task, List<WmsTaskLine> details) {
        if (ObjectUtils.isEmpty(details) || task == null) {
            return;
        }

        Long companyId = context.getCompanyId();

        // Tải toàn bộ master data và tồn vị trí một lần trước khi tính toán.
        Instant transDate = Instant.now();
        List<ItemLocationHistory> historiesToSave = new ArrayList<>();

        Set<Long> locationIds = details.stream()
                .flatMap(line -> java.util.stream.Stream.of(line.getFromLocationId(), line.getToLocationId()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> warehouseIds = details.stream().map(WmsTaskLine::getWarehouseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> siteIds = details.stream().map(WmsTaskLine::getSiteId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> itemIds = details.stream().map(WmsTaskLine::getItemId)
                .filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, Warehouse> warehouseMap;
        try (Stream<Warehouse> stream = warehouseIds.isEmpty()
                ? Stream.empty()
                : warehouseRepo.streamAllByCompanyIdAndIdIn(companyId, warehouseIds)) {
            warehouseMap = stream.collect(Collectors.toMap(
                    Warehouse::getId,
                    Function.identity()
            ));
        }

        warehouseMap.values().stream().map(Warehouse::getSiteId)
                .filter(Objects::nonNull).forEach(siteIds::add);

        Map<Long, Site> siteMap;
        try (Stream<Site> stream = siteIds.isEmpty()
                ? Stream.empty()
                : siteRepo.streamAllByCompanyIdAndIdIn(companyId, siteIds)) {
            siteMap = stream.collect(Collectors.toMap(
                    Site::getId,
                    Function.identity()
            ));
        }

        Map<Long, WarehouseLocation> locationMap;
        try (Stream<WarehouseLocation> stream = locationIds.isEmpty()
                ? Stream.empty()
                : warehouseLocationRepo.streamAllByCompanyIdAndIdIn(companyId, locationIds)) {
            locationMap = stream.collect(Collectors.toMap(
                    WarehouseLocation::getId,
                    Function.identity()
            ));
        }

        Map<String, ItemLocation> stockByKey;
        try (Stream<ItemLocation> stream =
                     siteIds.isEmpty() || warehouseIds.isEmpty()
                             || locationIds.isEmpty() || itemIds.isEmpty()
                             ? Stream.empty()
                             : itemLocationRepo
                             .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                                     companyId,
                                     siteIds,
                                     warehouseIds,
                                     locationIds,
                                     itemIds
                             )) {
            stockByKey = stream.collect(Collectors.toMap(
                    this::itemLocationKey,
                    Function.identity(),
                    (left, right) -> left,
                    HashMap::new
            ));
        }
        Set<String> touchedStockKeys = new LinkedHashSet<>();
        Set<String> createdInPlaceStockKeys = new HashSet<>();
        Map<Long, InvTransaction> transactionReferences = loadTransactionReferences(companyId, details);
        Map<Long, List<LotTransaction>> lotTransactionReferences = loadLotTransactionReferences(
                companyId, transactionReferences.keySet()
        );

        for (WmsTaskLine dtl : details) {
            InvTransaction transactionReference = transactionReferences.get(dtl.getRefId());
            Long sourceLocId = dtl.getFromLocationId();
            Long targetLocId = dtl.getToLocationId();
            boolean putAwayWithoutSource = sourceLocId == null
                    && targetLocId != null
                    && ApplicationConstants.WmsTaskType.PUT_AWAY.getCode().equals(task.getTaskType());
            if (putAwayWithoutSource) {
                // Hàng nhập kho chưa nằm ở một vị trí vật lý: phân bổ trực tiếp vào vị trí đích.
                sourceLocId = targetLocId;
            }
            Long warehouseId = dtl.getWarehouseId();
            Long siteId = dtl.getSiteId();
            Warehouse taskWarehouse = warehouseId != null ? warehouseMap.get(warehouseId) : null;
            Site taskSite = siteId != null ? siteMap.get(siteId) : null;
            if (taskSite != null && !Boolean.TRUE.equals(taskSite.getIsLocation())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_site_use_warehouse);
            }
            if (sourceLocId == null || targetLocId == null || dtl.getItemId() == null) {
                continue;
            }

            WarehouseLocation sourceLoc = validateTaskLocation(locationMap.get(sourceLocId), warehouseId, taskWarehouse);
            WarehouseLocation targetLoc = validateTaskLocation(locationMap.get(targetLocId), warehouseId, taskWarehouse);
            Long stockWarehouseId = warehouseId != null ? warehouseId : 0L;
            Long itemId = dtl.getItemId();
            Long lotId = dtl.getLotId();
            BigDecimal qty = dtl.getExecutedQuantity();
            Long stockSiteId = siteId != null ? siteId : 0L;
            String sourceKey = itemLocationKey(stockSiteId, stockWarehouseId, sourceLocId, itemId, lotId);

            if (qty == null || qty.signum() <= 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_invalid_executed_quantity,
                        dtl.getId());
            }

            if (Objects.equals(sourceLocId, targetLocId)) {
                if (!ApplicationConstants.WmsTaskType.PUT_AWAY.getCode().equals(task.getTaskType())) {
                    continue;
                }

                ItemLocation inPlaceStock = stockByKey.get(sourceKey);

                // Nếu GR đã ghi nhận tồn vật lý tại đúng vị trí này thì cất tại chỗ là no-op.
                // Nếu chưa có, PUT_AWAY phải khởi tạo tồn. Các dòng trùng vị trí trong cùng
                // lần duyệt tiếp tục cộng dồn vào bản ghi vừa tạo.
                if (inPlaceStock != null
                        && !createdInPlaceStockKeys.contains(sourceKey)
                        && !putAwayWithoutSource) {
                    continue;
                }
                if (inPlaceStock == null) {
                    inPlaceStock = ItemLocation.builder()
                            .id(SnowflakeId.getInstance().nextId())
                            .companyId(companyId)
                            .siteId(stockSiteId)
                            .warehouseId(stockWarehouseId)
                            .locationId(targetLocId)
                            .itemId(itemId)
                            .lotId(lotId)
                            .locationType(targetLoc.getType())
                            .unit(dtl.getUnit())
                            .onHand(BigDecimal.ZERO)
                            .allocated(BigDecimal.ZERO)
                            .available(BigDecimal.ZERO)
                            .isNew(true)
                            .build();
                    stockByKey.put(sourceKey, inPlaceStock);
                    createdInPlaceStockKeys.add(sourceKey);
                }

                applyQuantity(inPlaceStock, qty);
                touchedStockKeys.add(sourceKey);
                historiesToSave.add(ItemLocationHistory.builder()
                        .itemLocationId(inPlaceStock.getId())
                        .companyId(companyId)
                        .siteId(stockSiteId)
                        .warehouseId(stockWarehouseId)
                        .locationId(targetLocId)
                        .itemId(itemId)
                        .lotId(lotId)
                        .invHeaderId(invHeaderId(transactionReference))
                        .invTransactionId(invTransactionId(transactionReference))
                        .lotTransactionId(lotTransactionId(
                                lotTransactionReferences,
                                invTransactionId(transactionReference),
                                lotId,
                                targetLocId
                        ))
                        .transType(task.getTaskType())
                        .unit(dtl.getUnit())
                        .transDate(transDate)
                        .quantity(qty)
                        .onHand(inPlaceStock.getOnHand())
                        .allocated(inPlaceStock.getAllocated())
                        .available(inPlaceStock.getAvailable())
                        .command(ApplicationConstants.Command.INCREASE.name())
                        .refHeaderCode(dtl.getRefHeaderCode())
                        .refId(dtl.getRefId())
                        .cancelled(false)
                        .isNew(true)
                        .build());
                continue;
            }

            ItemLocation sourceStock = stockByKey.get(sourceKey);
            BigDecimal sourceOnHand = sourceStock != null && sourceStock.getOnHand() != null
                    ? sourceStock.getOnHand() : BigDecimal.ZERO;
            if (sourceStock == null || sourceOnHand.compareTo(qty) < 0) {
                throw new BusinessException(ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand);
            }

            applyQuantity(sourceStock, qty.negate());
            touchedStockKeys.add(sourceKey);

            ItemLocationHistory history = ItemLocationHistory.builder()
                    .itemLocationId(sourceStock.getId())
                    .companyId(companyId)
                    .siteId(stockSiteId)
                    .warehouseId(stockWarehouseId)
                    .locationId(sourceLocId)
                    .itemId(itemId)
                    .lotId(lotId)
                    .invHeaderId(invHeaderId(transactionReference))
                    .invTransactionId(invTransactionId(transactionReference))
                    .lotTransactionId(lotTransactionId(
                            lotTransactionReferences,
                            invTransactionId(transactionReference),
                            lotId,
                            sourceLocId
                    ))
                    .transType(task.getTaskType())
                    .unit(dtl.getUnit())
                    .transDate(transDate)
                    .quantity(qty)
                    .onHand(sourceStock.getOnHand())
                    .allocated(sourceStock.getAllocated())
                    .available(sourceStock.getAvailable())
                    .command(ApplicationConstants.Command.DECREASE.name())
                    .refHeaderCode(dtl.getRefHeaderCode())
                    .refId(dtl.getRefId())
                    .cancelled(false)
                    .isNew(true)
                    .build();

            historiesToSave.add(history);

            String targetKey = itemLocationKey(stockSiteId, stockWarehouseId, targetLocId, itemId, lotId);
            ItemLocation targetStock = stockByKey.computeIfAbsent(targetKey, key -> ItemLocation.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .companyId(companyId)
                    .siteId(stockSiteId)
                    .warehouseId(stockWarehouseId)
                    .locationId(targetLocId)
                    .itemId(itemId)
                    .lotId(lotId)
                    .locationType(targetLoc.getType())
                    .unit(dtl.getUnit())
                    .onHand(BigDecimal.ZERO)
                    .allocated(BigDecimal.ZERO)
                    .available(BigDecimal.ZERO)
                    .isNew(true)
                    .build());
            applyQuantity(targetStock, qty);
            touchedStockKeys.add(targetKey);

            ItemLocationHistory targetHistory = ItemLocationHistory.builder()
                    .itemLocationId(targetStock.getId())
                    .companyId(companyId)
                    .siteId(stockSiteId)
                    .warehouseId(stockWarehouseId)
                    .locationId(targetLocId)
                    .itemId(itemId)
                    .lotId(lotId)
                    .invHeaderId(invHeaderId(transactionReference))
                    .invTransactionId(invTransactionId(transactionReference))
                    .lotTransactionId(lotTransactionId(
                            lotTransactionReferences,
                            invTransactionId(transactionReference),
                            lotId,
                            targetLocId
                    ))
                    .transType(task.getTaskType())
                    .unit(dtl.getUnit())
                    .transDate(transDate)
                    .quantity(qty)
                    .onHand(targetStock.getOnHand())
                    .allocated(targetStock.getAllocated())
                    .available(targetStock.getAvailable())
                    .command(ApplicationConstants.Command.INCREASE.name())
                    .refHeaderCode(dtl.getRefHeaderCode())
                    .refId(dtl.getRefId())
                    .cancelled(false)
                    .isNew(true)
                    .build();
            historiesToSave.add(targetHistory);
        }

        if (!touchedStockKeys.isEmpty()) {
            itemLocationRepo.saveAll(touchedStockKeys.stream().map(stockByKey::get).toList());
        }
        if (!historiesToSave.isEmpty()) {
            itemLocationHistoryRepo.saveAll(historiesToSave);
            log.info("Saved {} location inventory history records for WmsTask code: {}", historiesToSave.size(), task.getCode());
        }
    }

    /**
     * Giảm tồn tại vị trí đã xác nhận khi phiếu GI được post.
     * Tổng tồn cấp kho được GICalculationHandler xử lý trong cùng transaction.
     */
    @Transactional
    public void decreaseTaskLocationStock(
            RequestContext context,
            WmsTask task,
            List<WmsTaskLine> details
    ) {
        if (ObjectUtils.isEmpty(details) || task == null) {
            return;
        }

        Long companyId = context.getCompanyId();
        Instant transDate = Instant.now();

        Set<Long> siteIds = details.stream()
                .map(WmsTaskLine::getSiteId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<Long> warehouseIds = details.stream()
                .map(WmsTaskLine::getWarehouseId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<Long> locationIds = details.stream()
                .map(WmsTaskLine::getFromLocationId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Set<Long> itemIds = details.stream()
                .map(WmsTaskLine::getItemId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());

        Map<String, ItemLocation> stockByKey;
        if (siteIds.isEmpty() || warehouseIds.isEmpty()
                || locationIds.isEmpty() || itemIds.isEmpty()) {
            stockByKey = new HashMap<>();
        } else {
            try (java.util.stream.Stream<ItemLocation> stream = itemLocationRepo
                    .streamAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                            companyId,
                            siteIds,
                            warehouseIds,
                            locationIds,
                            itemIds
                    )) {
                stockByKey = stream.collect(Collectors.toMap(
                        this::itemLocationKey,
                        Function.identity(),
                        (left, right) -> left,
                        HashMap::new
                ));
            }
        }

        Set<String> touchedKeys = new LinkedHashSet<>();
        List<ItemLocationHistory> histories = new ArrayList<>();
        Map<Long, InvTransaction> transactionReferences = loadTransactionReferences(companyId, details);
        Map<Long, List<LotTransaction>> lotTransactionReferences = loadLotTransactionReferences(
                companyId, transactionReferences.keySet()
        );

        for (WmsTaskLine line : details) {
            InvTransaction transactionReference = transactionReferences.get(line.getRefId());
            BigDecimal quantity = Optional.ofNullable(line.getExecutedQuantity())
                    .orElse(BigDecimal.ZERO);
            String key = itemLocationKey(
                    line.getSiteId(),
                    line.getWarehouseId(),
                    line.getFromLocationId(),
                    line.getItemId(),
                    line.getLotId()
            );
            ItemLocation stock = stockByKey.get(key);

            if (quantity.signum() <= 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.wms_task_line_validate_invalid_executed_quantity,
                        line.getId()
                );
            }
            if (stock == null || Optional.ofNullable(stock.getOnHand())
                    .orElse(BigDecimal.ZERO).compareTo(quantity) < 0) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.item_location_validate_not_enough_on_hand
                );
            }

            applyQuantity(stock, quantity.negate());
            touchedKeys.add(key);

            histories.add(ItemLocationHistory.builder()
                    .itemLocationId(stock.getId())
                    .companyId(companyId)
                    .siteId(line.getSiteId())
                    .warehouseId(line.getWarehouseId())
                    .locationId(line.getFromLocationId())
                    .itemId(line.getItemId())
                    .lotId(line.getLotId())
                    .invHeaderId(invHeaderId(transactionReference))
                    .invTransactionId(invTransactionId(transactionReference))
                    .lotTransactionId(lotTransactionId(
                            lotTransactionReferences,
                            invTransactionId(transactionReference),
                            line.getLotId(),
                            line.getFromLocationId()
                    ))
                    .transType(task.getTaskType())
                    .unit(line.getUnit())
                    .transDate(transDate)
                    .quantity(quantity)
                    .onHand(stock.getOnHand())
                    .allocated(stock.getAllocated())
                    .available(stock.getAvailable())
                    .command(ApplicationConstants.Command.DECREASE.name())
                    .refHeaderCode(line.getRefHeaderCode())
                    .refId(line.getRefId())
                    .cancelled(false)
                    .isNew(true)
                    .build());
        }

        itemLocationRepo.saveAll(touchedKeys.stream().map(stockByKey::get).toList());
        itemLocationHistoryRepo.saveAll(histories);
    }

    private Map<Long, InvTransaction> loadTransactionReferences(
            Long companyId,
            List<WmsTaskLine> details
    ) {
        Set<Long> transactionIds = details.stream()
                .filter(Objects::nonNull)
                .filter(this::hasInventoryTransactionReference)
                .map(WmsTaskLine::getRefId)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        if (transactionIds.isEmpty()) {
            return Map.of();
        }
        return invTransactionRepo.findAllByCompanyIdAndIdIn(companyId, transactionIds)
                .stream()
                .collect(Collectors.toMap(InvTransaction::getId, Function.identity()));
    }

    private boolean hasInventoryTransactionReference(WmsTaskLine line) {
        return Objects.equals(line.getRefType(), ApplicationConstants.WmsRefType.GR.getCode())
                || Objects.equals(line.getRefType(), ApplicationConstants.WmsRefType.GI.getCode());
    }

    private Long invHeaderId(InvTransaction transaction) {
        return transaction != null ? transaction.getInvHeaderId() : null;
    }

    private Long invTransactionId(InvTransaction transaction) {
        return transaction != null ? transaction.getId() : null;
    }

    private Map<Long, List<LotTransaction>> loadLotTransactionReferences(
            Long companyId,
            Set<Long> transactionIds
    ) {
        if (transactionIds.isEmpty()) {
            return Map.of();
        }
        return lotTransactionRepo.findAllByCompanyIdAndInvTransactionIdIn(companyId, transactionIds)
                .stream()
                .collect(Collectors.groupingBy(LotTransaction::getInvTransactionId));
    }

    private Long lotTransactionId(
            Map<Long, List<LotTransaction>> references,
            Long invTransactionId,
            Long lotId,
            Long locationId
    ) {
        if (invTransactionId == null) {
            return null;
        }
        List<LotTransaction> candidates = references.getOrDefault(invTransactionId, List.of());
        Optional<LotTransaction> exact = candidates.stream()
                .filter(transaction -> Objects.equals(transaction.getLotId(), lotId))
                .filter(transaction -> Objects.equals(transaction.getLocationId(), locationId))
                .findFirst();
        if (exact.isPresent()) {
            return exact.get().getId();
        }
        List<LotTransaction> sameLot = candidates.stream()
                .filter(transaction -> Objects.equals(transaction.getLotId(), lotId))
                .toList();
        return sameLot.size() == 1 ? sameLot.get(0).getId() : null;
    }

    private WarehouseLocation validateTaskLocation(WarehouseLocation location, Long warehouseId, Warehouse taskWarehouse) {
        if (location == null) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
        }
        if (warehouseId != null && location.getWarehouseId() != null
                && !Objects.equals(warehouseId, location.getWarehouseId())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_not_belong_warehouse);
        }
        if (!Boolean.TRUE.equals(location.getIsLeaf())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
        }
        if (taskWarehouse != null && ObjectUtils.isNotEmpty(taskWarehouse.getMaxLocationType())
                && ObjectUtils.isNotEmpty(location.getType())) {
            try {
                ApplicationConstants.WarehouseType maxType =
                        ApplicationConstants.WarehouseType.fromValue(taskWarehouse.getMaxLocationType());
                ApplicationConstants.WarehouseType locationType =
                        ApplicationConstants.WarehouseType.fromValue(location.getType());
                if (!maxType.allowType(locationType)) {
                    throw new BusinessException(
                            ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_type_exceeding_level);
                }
            } catch (IllegalArgumentException ignored) {
                // Master-data validation owns unsupported location type values.
            }
        }
        return location;
    }

    private void applyQuantity(ItemLocation stock, BigDecimal delta) {
        BigDecimal onHand = Optional.ofNullable(stock.getOnHand()).orElse(BigDecimal.ZERO).add(delta);
        BigDecimal allocated = Optional.ofNullable(stock.getAllocated()).orElse(BigDecimal.ZERO);
        stock.setOnHand(onHand);
        stock.setAvailable(onHand.subtract(allocated));
    }

    private String itemLocationKey(ItemLocation stock) {
        return itemLocationKey(stock.getSiteId(), stock.getWarehouseId(), stock.getLocationId(),
                stock.getItemId(), stock.getLotId());
    }

    private String itemLocationKey(Long siteId, Long warehouseId, Long locationId, Long itemId, Long lotId) {
        return Arrays.asList(siteId, warehouseId, locationId, itemId, lotId).toString();
    }
}
