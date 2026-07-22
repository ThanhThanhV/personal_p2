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
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Processor xử lý Tồn kho Vị trí Chi tiết (ItemLocation) và Lịch sử Biến động Vị trí (ItemLocationHistory).
 * Chạy độc lập và không ảnh hưởng tới tồn kho cấp Kho (ItemWarehouse).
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

            ItemLocation itemLoc = itemLocationRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndLocationIdAndItemIdAndLotId(
                    companyId, siteId, warehouseId, locationId, itemId, lotId
            ).orElseGet(() -> itemLocationRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndLocationIdAndItemId(
                    companyId, siteId, warehouseId, locationId, itemId
            ).orElse(null));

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

            ItemLocation savedLoc = itemLocationRepo.save(itemLoc);

            ItemLocationHistory history = ItemLocationHistory.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .itemLocationId(savedLoc.getId())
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
                    .onHand(savedLoc.getOnHand())
                    .allocated(savedLoc.getAllocated())
                    .available(savedLoc.getAvailable())
                    .command(command)
                    .refHeaderCode(tx.getRefHeaderCode())
                    .refLineId(tx.getRefId())
                    .cancelled(false)
                    .build();

            historiesToSave.add(history);
        }

        if (!historiesToSave.isEmpty()) {
            itemLocationHistoryRepo.saveAll(historiesToSave);
            log.info("Saved {} location inventory history records for InvHeader code: {}", historiesToSave.size(), header.getCode());
        }
    }

    @Transactional
    public void processTaskLocationStock(RequestContext context, com.xdp.inv.wms.operation.model.WmsTask task, List<com.xdp.inv.wms.operation.model.WmsTaskDetail> details) {
        if (ObjectUtils.isEmpty(details) || task == null) {
            return;
        }

        Long companyId = context.getCompanyId();
        Warehouse taskWarehouse = task.getWarehouseId() != null ? warehouseRepo.findByCompanyIdAndId(companyId, task.getWarehouseId()).orElse(null) : null;
        Long siteId = task.getSiteId() != null ? task.getSiteId() : (taskWarehouse != null ? taskWarehouse.getSiteId() : null);
        Site taskSite = siteId != null ? siteRepo.findByCompanyIdAndId(companyId, siteId).orElse(null) : null;

        // 1. Kiểm tra Nhà máy (Site) có bật cấu hình sử dụng vị trí (isLocation = true) hay chưa
        if (taskSite != null && !Boolean.TRUE.equals(taskSite.getIsLocation())) {
            throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_site_use_warehouse);
        }

        Instant transDate = Instant.now();
        List<ItemLocationHistory> historiesToSave = new ArrayList<>();

        for (com.xdp.inv.wms.operation.model.WmsTaskDetail dtl : details) {
            Long targetLocId = dtl.getToLocationId() != null ? dtl.getToLocationId() : dtl.getFromLocationId();
            if (targetLocId == null || dtl.getItemId() == null) {
                continue;
            }

            WarehouseLocation loc = warehouseLocationRepo.findByCompanyIdAndId(companyId, targetLocId).orElse(null);
            if (loc == null) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_not_found);
            }

            // 2. Kiểm tra Vị trí phải thuộc đúng Kho của tác vụ
            if (task.getWarehouseId() != null && loc.getWarehouseId() != null && !Objects.equals(task.getWarehouseId(), loc.getWarehouseId())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_not_belong_warehouse);
            }

            // 3. Kiểm tra Vị trí phải là Nút lá (isLeaf = true)
            if (!Boolean.TRUE.equals(loc.getIsLeaf())) {
                throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_leaf);
            }

            // 4. Kiểm tra Loại vị trí không vượt quá Cấp độ tối đa của Kho (maxLocationType)
            if (taskWarehouse != null && ObjectUtils.isNotEmpty(taskWarehouse.getMaxLocationType()) && ObjectUtils.isNotEmpty(loc.getType())) {
                try {
                    ApplicationConstants.WarehouseType maxTypeEnum = ApplicationConstants.WarehouseType.fromValue(taskWarehouse.getMaxLocationType());
                    ApplicationConstants.WarehouseType locTypeEnum = ApplicationConstants.WarehouseType.fromValue(loc.getType());
                    if (!maxTypeEnum.allowType(locTypeEnum)) {
                        throw new BusinessException(ApplicationConstants.ValidationCode.warehouse_location_validate_invalid_type_exceeding_level);
                    }
                } catch (IllegalArgumentException ignored) {}
            }

            Long warehouseId = task.getWarehouseId() != null ? task.getWarehouseId() : 0L;
            Long itemId = dtl.getItemId();
            Long lotId = dtl.getLotId();
            BigDecimal qty = dtl.getExecutedQuantity() != null && dtl.getExecutedQuantity().compareTo(BigDecimal.ZERO) > 0 ? dtl.getExecutedQuantity() : dtl.getQuantity();

            ItemLocation itemLoc = itemLocationRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndLocationIdAndItemIdAndLotId(
                    companyId, siteId != null ? siteId : 0L, warehouseId, targetLocId, itemId, lotId
            ).orElseGet(() -> itemLocationRepo.findByCompanyIdAndSiteIdAndWarehouseIdAndLocationIdAndItemId(
                    companyId, siteId != null ? siteId : 0L, warehouseId, targetLocId, itemId
            ).orElse(null));

            if (itemLoc == null) {
                itemLoc = ItemLocation.builder()
                        .id(SnowflakeId.getInstance().nextId())
                        .companyId(companyId)
                        .siteId(siteId != null ? siteId : 0L)
                        .warehouseId(warehouseId)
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

            ItemLocation savedLoc = itemLocationRepo.save(itemLoc);

            ItemLocationHistory history = ItemLocationHistory.builder()
                    .id(SnowflakeId.getInstance().nextId())
                    .itemLocationId(savedLoc.getId())
                    .companyId(companyId)
                    .siteId(siteId != null ? siteId : 0L)
                    .warehouseId(warehouseId)
                    .locationId(targetLocId)
                    .itemId(itemId)
                    .lotId(lotId)
                    .transType(task.getTaskType())
                    .unit(dtl.getUnit())
                    .transDate(transDate)
                    .quantity(qty)
                    .onHand(savedLoc.getOnHand())
                    .allocated(savedLoc.getAllocated())
                    .available(savedLoc.getAvailable())
                    .command("INCREASE")
                    .refHeaderCode(dtl.getRefHeaderCode() != null ? dtl.getRefHeaderCode() : task.getRefCode())
                    .refLineId(dtl.getRefLineId())
                    .cancelled(false)
                    .build();

            historiesToSave.add(history);
        }

        if (!historiesToSave.isEmpty()) {
            itemLocationHistoryRepo.saveAll(historiesToSave);
            log.info("Saved {} location inventory history records for WmsTask code: {}", historiesToSave.size(), task.getCode());
        }
    }
}
