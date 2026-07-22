package com.xdp.inv.handler.sync_calculation.common;

import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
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
import java.util.stream.Collectors;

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
                        .build();
            }

            BigDecimal currentOnHand = itemLoc.getOnHand() != null ? itemLoc.getOnHand() : BigDecimal.ZERO;
            BigDecimal currentAllocated = itemLoc.getAllocated() != null ? itemLoc.getAllocated() : BigDecimal.ZERO;

            if ("INCREASE".equalsIgnoreCase(command)) {
                itemLoc.setOnHand(currentOnHand.add(qty));
            } else if ("DECREASE".equalsIgnoreCase(command)) {
                itemLoc.setOnHand(currentOnHand.subtract(qty));
            }
            itemLoc.setAvailable(itemLoc.getOnHand().subtract(currentAllocated));

            stockByKey.put(stockKey, itemLoc);
            touchedStockKeys.add(stockKey);

            ItemLocationHistory history = ItemLocationHistory.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .itemLocationId(itemLoc.getId())
                    .companyId(companyId)
                    .siteId(siteId)
                    .warehouseId(warehouseId)
                    .locationId(locationId)
                    .itemId(itemId)
                    .lotId(lotId)
                    .invHeaderId(header.getId())
                    .invTransactionId(tx.getId())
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
    public void processTaskLocationStock(RequestContext context, com.xdp.inv.wms.operation.model.WmsTask task, List<com.xdp.inv.wms.operation.model.WmsTaskLine> details) {
        if (ObjectUtils.isEmpty(details) || task == null) {
            return;
        }

        Long companyId = context.getCompanyId();

        // Tải toàn bộ master data và tồn vị trí một lần trước khi tính toán.
        Instant transDate = Instant.now();
        List<ItemLocationHistory> historiesToSave = new ArrayList<>();

        Set<Long> targetLocationIds = details.stream()
                .flatMap(line -> java.util.stream.Stream.of(line.getFromLocationId(), line.getToLocationId()))
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> warehouseIds = details.stream().map(com.xdp.inv.wms.operation.model.WmsTaskLine::getWarehouseId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> siteIds = details.stream().map(com.xdp.inv.wms.operation.model.WmsTaskLine::getSiteId)
                .filter(Objects::nonNull).collect(Collectors.toSet());
        Set<Long> itemIds = details.stream().map(com.xdp.inv.wms.operation.model.WmsTaskLine::getItemId)
                .filter(Objects::nonNull).collect(Collectors.toSet());

        Map<Long, Warehouse> warehouseMap = warehouseIds.isEmpty() ? Map.of()
                : warehouseRepo.findAllById(warehouseIds).stream()
                .filter(warehouse -> Objects.equals(companyId, warehouse.getCompanyId()))
                .collect(Collectors.toMap(Warehouse::getId, warehouse -> warehouse));
        warehouseMap.values().stream().map(Warehouse::getSiteId)
                .filter(Objects::nonNull).forEach(siteIds::add);
        Map<Long, Site> siteMap = siteIds.isEmpty() ? Map.of()
                : siteRepo.findAllById(siteIds).stream()
                .filter(site -> Objects.equals(companyId, site.getCompanyId()))
                .collect(Collectors.toMap(Site::getId, site -> site));
        Map<Long, WarehouseLocation> locationMap = targetLocationIds.isEmpty() ? Map.of()
                : warehouseLocationRepo.findAllById(targetLocationIds).stream()
                .filter(location -> Objects.equals(companyId, location.getCompanyId()))
                .collect(Collectors.toMap(WarehouseLocation::getId, location -> location));
        Map<String, ItemLocation> stockByKey =
                siteIds.isEmpty() || warehouseIds.isEmpty() || targetLocationIds.isEmpty() || itemIds.isEmpty()
                        ? new HashMap<>()
                        : itemLocationRepo.findAllByCompanyIdAndSiteIdInAndWarehouseIdInAndLocationIdInAndItemIdIn(
                                companyId, siteIds, warehouseIds, targetLocationIds, itemIds).stream()
                        .collect(Collectors.toMap(this::itemLocationKey, stock -> stock, (left, right) -> left, HashMap::new));
        Set<String> touchedStockKeys = new LinkedHashSet<>();

        for (com.xdp.inv.wms.operation.model.WmsTaskLine dtl : details) {
            Long targetLocId = dtl.getToLocationId() != null ? dtl.getToLocationId() : dtl.getFromLocationId();
            Long warehouseId = dtl.getWarehouseId();
            Long siteId = dtl.getSiteId();
            Warehouse taskWarehouse = warehouseId != null ? warehouseMap.get(warehouseId) : null;
            Site taskSite = siteId != null ? siteMap.get(siteId) : null;
            if (taskSite != null && !Boolean.TRUE.equals(taskSite.getIsLocation())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_site_use_warehouse);
            }
            if (targetLocId == null || dtl.getItemId() == null) {
                continue;
            }

            WarehouseLocation loc = locationMap.get(targetLocId);
            if (loc == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
            }

            // Vị trí đích phải thuộc đúng kho của dòng tác vụ.
            if (warehouseId != null && loc.getWarehouseId() != null && !Objects.equals(warehouseId, loc.getWarehouseId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_not_belong_warehouse);
            }

            // Chỉ cho phép ghi tồn vào vị trí lá.
            if (!Boolean.TRUE.equals(loc.getIsLeaf())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
            }

            // Loại vị trí không được vượt quá cấp tối đa cấu hình trên kho.
            if (taskWarehouse != null && ObjectUtils.isNotEmpty(taskWarehouse.getMaxLocationType()) && ObjectUtils.isNotEmpty(loc.getType())) {
                try {
                    ApplicationConstants.WarehouseType maxTypeEnum = ApplicationConstants.WarehouseType.fromValue(taskWarehouse.getMaxLocationType());
                    ApplicationConstants.WarehouseType locTypeEnum = ApplicationConstants.WarehouseType.fromValue(loc.getType());
                    if (!maxTypeEnum.allowType(locTypeEnum)) {
                        throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_type_exceeding_level);
                    }
                } catch (IllegalArgumentException ignored) {}
            }

            Long stockWarehouseId = warehouseId != null ? warehouseId : 0L;
            Long itemId = dtl.getItemId();
            Long lotId = dtl.getLotId();
            BigDecimal qty = dtl.getExecutedQuantity() != null && dtl.getExecutedQuantity().compareTo(BigDecimal.ZERO) > 0 ? dtl.getExecutedQuantity() : dtl.getQuantity();

            String stockKey = itemLocationKey(siteId != null ? siteId : 0L, stockWarehouseId,
                    targetLocId, itemId, lotId);
            ItemLocation itemLoc = stockByKey.get(stockKey);

            if (itemLoc == null) {
                itemLoc = ItemLocation.builder()
                        .id(SnowflakeId.getInstance().nextId())
                        .companyId(companyId)
                        .siteId(siteId != null ? siteId : 0L)
                        .warehouseId(stockWarehouseId)
                        .locationId(targetLocId)
                        .itemId(itemId)
                        .lotId(lotId)
                        .locationType(loc.getType())
                        .unit(dtl.getUnit())
                        .onHand(BigDecimal.ZERO)
                        .allocated(BigDecimal.ZERO)
                        .available(BigDecimal.ZERO)
                        .build();
            }

            BigDecimal currentOnHand = itemLoc.getOnHand() != null ? itemLoc.getOnHand() : BigDecimal.ZERO;
            BigDecimal currentAllocated = itemLoc.getAllocated() != null ? itemLoc.getAllocated() : BigDecimal.ZERO;

            itemLoc.setOnHand(currentOnHand.add(qty));
            itemLoc.setAvailable(itemLoc.getOnHand().subtract(currentAllocated));

            stockByKey.put(stockKey, itemLoc);
            touchedStockKeys.add(stockKey);

            ItemLocationHistory history = ItemLocationHistory.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .itemLocationId(itemLoc.getId())
                    .companyId(companyId)
                    .siteId(siteId != null ? siteId : 0L)
                    .warehouseId(stockWarehouseId)
                    .locationId(targetLocId)
                    .itemId(itemId)
                    .lotId(lotId)
                    .transType(task.getTaskType())
                    .unit(dtl.getUnit())
                    .transDate(transDate)
                    .quantity(qty)
                    .onHand(itemLoc.getOnHand())
                    .allocated(itemLoc.getAllocated())
                    .available(itemLoc.getAvailable())
                    .command("INCREASE")
                    .refHeaderCode(dtl.getRefHeaderCode())
                    .refId(dtl.getRefId())
                    .cancelled(false)
                    .build();

            historiesToSave.add(history);
        }

        if (!touchedStockKeys.isEmpty()) {
            itemLocationRepo.saveAll(touchedStockKeys.stream().map(stockByKey::get).toList());
        }
        if (!historiesToSave.isEmpty()) {
            itemLocationHistoryRepo.saveAll(historiesToSave);
            log.info("Saved {} location inventory history records for WmsTask code: {}", historiesToSave.size(), task.getCode());
        }
    }

    private String itemLocationKey(ItemLocation stock) {
        return itemLocationKey(stock.getSiteId(), stock.getWarehouseId(), stock.getLocationId(),
                stock.getItemId(), stock.getLotId());
    }

    private String itemLocationKey(Long siteId, Long warehouseId, Long locationId, Long itemId, Long lotId) {
        return Arrays.asList(siteId, warehouseId, locationId, itemId, lotId).toString();
    }
}
