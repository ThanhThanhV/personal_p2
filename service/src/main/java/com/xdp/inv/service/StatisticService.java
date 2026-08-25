/*
package com.xdp.inv.service;

import com.xdp.inv.dto.response.LotWarehouseStatistic;
import com.xdp.inv.model.*;
import com.xdp.inv.repository.*;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
@Slf4j
public class StatisticService {
    @Autowired
    private LotMasterRepo lotMasterRepo;
    @Autowired
    private ItemWarehouseRepo itemWarehouseRepo;
    @Autowired
    private ItemSiteRepo itemSiteRepo;
    @Autowired
    private SiteRepo siteRepo;
    @Autowired
    private WarehouseRepo warehouseRepo;
    @Autowired
    private ItemRepo itemRepo;


    @Transactional
    public void createStatisticWarehouse(RequestContext context, Long siteId, Long warehouseId) {
        log.info("Starting warehouse statistics for siteId: {}, warehouseId: {}", siteId, warehouseId);
        
        String siteCode = siteRepo.findByCompanyIdAndId(context.getCompanyId(), siteId)
                .map(Site::getCode).orElse(null);
        String warehouseCode = warehouseRepo.findByCompanyIdAndId(context.getCompanyId(), warehouseId)
                .map(Warehouse::getCode).orElse(null);

        // Lấy tất cả lot active và group theo itemId và unit
        Map<String, List<LotWarehouseStatistic>> lotGroupedByItemAndUnit = lotMasterRepo
                .getAllLotActive(context.getCompanyId(), siteId, warehouseId)
                .collect(Collectors.groupingBy(lot -> lot.getItemCode() + "_" + lot.getUnit()));

        log.info("Found {} item-unit combinations to process", lotGroupedByItemAndUnit.size());
        List<ItemWarehouse> itemWarehouses = new ArrayList<>();
        List<ItemSite> itemSites = new ArrayList<>();
        // Xử lý từng item-unit combination
        lotGroupedByItemAndUnit.forEach((itemUnitKey, lots) -> {
            try {
                Long itemId = lots.get(0).getItemCode();
                String unit = lots.get(0).getUnit();

                String itemCode = itemRepo.findByCompanyIdAndId(context.getCompanyId(), itemId)
                        .map(Item::getCode).orElse(null);

                log.debug("Processing item-unit combination: {} ({} lots)", itemUnitKey, lots.size());

                // Tạo ItemWarehouse tổng hợp cho item-unit (group theo type)
                createAggregatedItemWareHouse(context, siteId, siteCode, warehouseId, warehouseCode, itemId, itemCode, unit, lots, itemWarehouses);
                // Tính toán và tạo/cập nhật ItemSite cho từng unit
                ItemSite itemSite = calculateAndUpdateItemSite(context, siteId, siteCode, itemId, itemCode, unit, lots);
                if (itemSite != null) {
                    itemSites.add(itemSite);
                }
            } catch (Exception e) {
                log.error("Error processing item-unit combination {}: {}", itemUnitKey, e.getMessage(), e);
            }
        });
        // Lưu dữ liệu
        if (!itemWarehouses.isEmpty()) {
            itemWarehouseRepo.saveAll(itemWarehouses);
            log.info("Saved {} ItemWarehouse records", itemWarehouses.size());

            // Log summary of saved data
            double totalOnHand = itemWarehouses.stream().mapToDouble(ItemWarehouse::getOnHand).sum();
            double totalAllocated = itemWarehouses.stream().mapToDouble(ItemWarehouse::getAllocated).sum();
            double totalAvailable = itemWarehouses.stream().mapToDouble(ItemWarehouse::getAvailable).sum();
            log.info("ItemWarehouse summary - Total onHand: {}, Total allocated: {}, Total available: {}",
                    totalOnHand, totalAllocated, totalAvailable);
        } else {
            log.warn("No ItemWarehouse records to save - check if lot data exists");
        }

        if (!itemSites.isEmpty()) {
            itemSiteRepo.saveAll(itemSites);
            log.info("Saved {} ItemSite records", itemSites.size());

            // Log summary of saved data
            double totalSiteAvailable = itemSites.stream().mapToDouble(ItemSite::getAvailable).sum();
            log.info("ItemSite summary - Total available: {}", totalSiteAvailable);
        } else {
            log.warn("No ItemSite records to save - check if lot data exists");
        }

        log.info("Completed warehouse statistics for siteId: {}, warehouseId: {}", siteId, warehouseId);
    }

    */
/**
     * Tạo thống kê kho lưu trữ cho tất cả warehouse trong site
     *//*

    @Transactional
    public void createStatisticWarehouseForSite(RequestContext context, Long siteId) {
        log.info("Starting warehouse statistics for entire site: {}", siteId);

        // TODO: Implement logic để lấy tất cả warehouse trong site
        // Có thể sử dụng WarehouseService hoặc WarehouseRepo để lấy danh sách warehouse
        // Sau đó gọi createStatisticWarehouse cho từng warehouse

        log.info("Completed warehouse statistics for site: {}", siteId);
    }

    */
/**
     * Tạo thống kê kho lưu trữ cho toàn bộ hệ thống
     *//*

    @Transactional
    public void createStatisticWarehouseForAll(RequestContext context) {
        log.info("Starting warehouse statistics for entire system");

        // TODO: Implement logic để lấy tất cả site và warehouse
        // Có thể sử dụng SiteService và WarehouseService để lấy danh sách
        // Sau đó gọi createStatisticWarehouse cho từng cặp site-warehouse

        log.info("Completed warehouse statistics for entire system");
    }

    */
/**
     * Lấy thông tin thống kê kho lưu trữ cho site và warehouse cụ thể
     *//*

    public Map<String, Object> getWarehouseStatistic(RequestContext context, Long siteId, Long warehouseId) {
        log.info("Getting warehouse statistics for siteId: {}, warehouseId: {}", siteId, warehouseId);

        // TODO: Implement logic để lấy thông tin thống kê từ ItemWarehouse và ItemSite
        // Có thể tạo DTO response để trả về thông tin tổng hợp

        return Map.of(
                "siteId", siteId,
                "warehouseId", warehouseId,
                "message", "Thống kê kho lưu trữ",
                "timestamp", System.currentTimeMillis()
        );
    }

    */
/**
     * Lấy thông tin thống kê kho lưu trữ cho toàn bộ site
     *//*

    public Map<String, Object> getWarehouseStatisticForSite(RequestContext context, Long siteId) {
        log.info("Getting warehouse statistics for site: {}", siteId);

        // TODO: Implement logic để lấy thông tin thống kê cho toàn bộ site
        // Có thể group theo warehouse và trả về tổng hợp

        return Map.of(
                "siteId", siteId,
                "message", "Thống kê kho lưu trữ cho site",
                "timestamp", System.currentTimeMillis()
        );
    }

    */
/**
     * Tính toán và cập nhật ItemSite dựa trên các lot của item-unit
     *//*

    private ItemSite calculateAndUpdateItemSite(RequestContext context, Long siteId, String siteCode, Long itemId, String itemCode, String unit, List<LotWarehouseStatistic> lots) {
        if (lots.isEmpty()) {
            return null;
        }
        // Lấy ItemSite hiện tại hoặc tạo mới cho item-unit combination
        ItemSite itemSite = itemSiteRepo.findByCompanyIdAndSiteIdAndItemIdAndUnit(context.getCompanyId(), siteId, itemId, unit)
                .orElse(ItemSite.of(context, siteId, itemId, unit));

        itemSite.setSiteCode(siteCode);
        itemSite.setItemCode(itemCode);

        // Tính toán số lượng tổng hợp
        calculateQuantities(itemSite, lots);
        // Tính toán giá dựa trên pricing method
        String pricingMethodStr = lots.get(0).getPricingMethod();
        ApplicationConstants.PricingMethod pricingMethod = ApplicationConstants.PricingMethod.valueOf(pricingMethodStr.toUpperCase());
        calculateCosts(itemSite, lots, pricingMethod);

        // Tính standard cost (có thể là giá trung bình hoặc giá cuối cùng)
        calculateStandardCost(itemSite, lots, pricingMethodStr);

        // Cập nhật thông tin audit
        itemSite.setUpdateBy(context.getRequester());
        itemSite.setModifiedDate(context.getRequestTime());

        return itemSite;
    }

    */
/**
     * Tính toán số lượng tổng hợp cho ItemSite dựa trên type của lot
     *//*

    private void calculateQuantities(ItemSite itemSite, List<LotWarehouseStatistic> lots) {
        // Log để debug dữ liệu đầu vào
        log.debug("Calculating quantities for ItemSite item {} unit {}: {} lots",
                itemSite.getItemCode(), itemSite.getUnit(), lots.size());

        // Tính tổng available (onHand) - tất cả lot có available > 0
        double totalAvailable = lots.stream()
                .filter(lot -> lot.getAvailable() != null && lot.getAvailable() > 0)
                .mapToDouble(LotWarehouseStatistic::getAvailable)
                .sum();

        // Tính tổng onPO - các lot có type = "po" và available > 0
        double totalOnPO = lots.stream()
                .filter(lot -> lot.getAvailable() != null && lot.getAvailable() > 0)
                .filter(lot -> "po".equalsIgnoreCase(lot.getType()))
                .mapToDouble(LotWarehouseStatistic::getAvailable)
                .sum();

        // Tính tổng onSO - các lot có type = "so" và available > 0
        double totalOnSO = lots.stream()
                .filter(lot -> lot.getAvailable() != null && lot.getAvailable() > 0)
                .filter(lot -> "so".equalsIgnoreCase(lot.getType()))
                .mapToDouble(LotWarehouseStatistic::getAvailable)
                .sum();

        // Log thông tin để debug
        log.debug("Item {} unit {} - Available: {}, OnPO: {}, OnSO: {}",
                itemSite.getItemCode(), itemSite.getUnit(), totalAvailable, totalOnPO, totalOnSO);

        // Tính tổng cho các type khác (nếu có)
        Map<String, Double> otherTypes = lots.stream()
                .filter(lot -> lot.getAvailable() != null && lot.getAvailable() > 0)
                .filter(lot -> !"po".equalsIgnoreCase(lot.getType()) && !"so".equalsIgnoreCase(lot.getType()))
                .collect(Collectors.groupingBy(
                        LotWarehouseStatistic::getType,
                        Collectors.summingDouble(LotWarehouseStatistic::getAvailable)
                ));

        itemSite.setAvailable(totalAvailable);

        // Set type dựa trên type phổ biến nhất trong lots
        String mostCommonType = lots.stream()
                .filter(lot -> lot.getAvailable() != null && lot.getAvailable() > 0)
                .collect(Collectors.groupingBy(LotWarehouseStatistic::getType, Collectors.counting()))
                .entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse("available");
        itemSite.setType(mostCommonType);

        // Log các type khác để debug
        if (!otherTypes.isEmpty()) {
            log.debug("Found other types for item {} unit {}: {}",
                    itemSite.getItemCode(), itemSite.getUnit(), otherTypes);
        }
    }

    */
/**
     * Tính toán các loại giá cho ItemSite dựa trên pricing method
     *//*

    private void calculateCosts(ItemSite itemSite, List<LotWarehouseStatistic> lots, ApplicationConstants.PricingMethod pricingMethod) {
        switch (pricingMethod) {
            case ApplicationConstants.PricingMethod.MOVING_AVERAGE:
                calculateAverageCost(itemSite, lots);
                break;
            case ApplicationConstants.PricingMethod.FIFO:
                calculateFIFOCost(itemSite, lots);
                break;
            case ApplicationConstants.PricingMethod.LIFO:
                calculateLIFOCost(itemSite, lots);
                break;
            case ApplicationConstants.PricingMethod.FEFO:
                calculateDateCost(itemSite, lots);
                break;
            case ApplicationConstants.PricingMethod.LOT:
                calculateLotCost(itemSite, lots);
                break;
            default:
                log.warn("Unknown pricing method: {}, using AVERAGE", pricingMethod);
                calculateAverageCost(itemSite, lots);
                break;
        }
    }

    */
/**
     * Tính giá trung bình (AVERAGE)
     *//*

    private void calculateAverageCost(ItemSite itemSite, List<LotWarehouseStatistic> lots) {
        // Lọc các lot có available > 0
        List<LotWarehouseStatistic> availableLots = lots.stream().filter(lot -> lot.getAvailable() > 0).toList();

        if (availableLots.isEmpty()) {
            return;
        }
        // Tính tổng giá trị và tổng số lượng
        double totalValue = 0.0;
        double totalQuantity = 0.0;

        for (LotWarehouseStatistic lot : availableLots) {
            double unitCost = getUnitCostFromLot(lot);
            double quantity = lot.getAvailable();
            totalValue += unitCost * quantity;
            totalQuantity += quantity;
        }

        if (totalQuantity > 0) {
            double averageCost = totalValue / totalQuantity;
            itemSite.setAverageCost(roundTo2Decimals(averageCost));
            itemSite.setLastCost(roundTo2Decimals(averageCost));
        }
    }

    */
/**
     * Tính giá FIFO (First In, First Out)
     *//*

    private void calculateFIFOCost(ItemSite itemSite, List<LotWarehouseStatistic> lots) {
        // Lọc các lot có available > 0 và sắp xếp theo thứ tự (đã được sắp xếp trong query)
        List<LotWarehouseStatistic> availableLots = lots.stream()
                .filter(lot -> lot.getAvailable() > 0)
                .collect(Collectors.toList());

        if (!availableLots.isEmpty()) {
            // Lấy lot đầu tiên (FIFO) - đã được sắp xếp theo createDate asc
            double unitCost = getUnitCostFromLot(availableLots.get(0));
            itemSite.setLastCost(roundTo2Decimals(unitCost));
        }
    }

    */
/**
     * Tính giá LIFO (Last In, First Out)
     *//*

    private void calculateLIFOCost(ItemSite itemSite, List<LotWarehouseStatistic> lots) {
        // Lọc các lot có available > 0 (đã được sắp xếp theo createDate asc trong query)
        List<LotWarehouseStatistic> availableLots = lots.stream().filter(lot -> lot.getAvailable() > 0).toList();
        if (!availableLots.isEmpty()) {
            // Lấy lot cuối cùng (LIFO) - lot mới nhất
            double unitCost = getUnitCostFromLot(availableLots.get(availableLots.size() - 1));
            itemSite.setLastCost(roundTo2Decimals(unitCost));
        }
    }

    */
/**
     * Tính giá theo ngày (DATE)
     *//*

    private void calculateDateCost(ItemSite itemSite, List<LotWarehouseStatistic> lots) {
        // Tương tự FIFO nhưng sắp xếp theo ngày
        calculateFIFOCost(itemSite, lots);
    }

    */
/**
     * Tính giá theo lot (LOT)
     *//*

    private void calculateLotCost(ItemSite itemSite, List<LotWarehouseStatistic> lots) {
        // Sử dụng giá trung bình của tất cả lot
        calculateAverageCost(itemSite, lots);
    }

    */
/**
     * Lấy unit cost từ lot
     *//*

    private double getUnitCostFromLot(LotWarehouseStatistic lot) {
        return lot.getUnitCost() != null ? lot.getUnitCost() : 0.0;
    }

    */
/**
     * Tạo ItemWarehouse tổng hợp theo loại từ type của lot
     * Mỗi item-unit sẽ có 1 record ItemWarehouse cho mỗi type, tổng hợp số lượng từ tất cả lot cùng type và unit
     *//*

    private void createAggregatedItemWareHouse(RequestContext context, Long siteId, String siteCode,
                                               Long warehouseId, String warehouseCode,
                                               Long itemId, String itemCode,
                                               String unit, List<LotWarehouseStatistic> lots,
                                               List<ItemWarehouse> itemWarehouses) {
        // Log để debug dữ liệu đầu vào
        log.debug("Processing lots for item {} unit {}: {} lots", itemId, unit, lots.size());
        for (LotWarehouseStatistic lot : lots) {
            log.debug("Lot: type={}, available={}, itemId={}, unit={}",
                    lot.getType(), lot.getAvailable(), lot.getItemCode(), lot.getUnit());
        }

        // Tính tổng available (tất cả lot có available > 0) - đây là onHand thực tế
        double totalOnHand = lots.stream()
                .filter(lot -> lot.getAvailable() != null && lot.getAvailable() > 0)
                .mapToDouble(LotWarehouseStatistic::getAvailable)
                .sum();

        // Tính tổng allocated (các lot có type = "so" và available > 0)
        double totalAllocated = lots.stream()
                .filter(lot -> lot.getAvailable() != null && lot.getAvailable() > 0)
                .filter(lot -> "so".equalsIgnoreCase(lot.getType()))
                .mapToDouble(LotWarehouseStatistic::getAvailable)
                .sum();

        // Available = onHand - allocated
        double availableNet = totalOnHand - totalAllocated;

        log.debug("Calculated for item {} unit {}: onHand={}, allocated={}, available={}",
                itemId, unit, totalOnHand, totalAllocated, availableNet);

        // Chỉ tạo/cập nhật record nếu có dữ liệu thực tế
        if (totalOnHand > 0 || totalAllocated > 0 || availableNet != 0) {
            Optional<ItemWarehouse> existing = itemWarehouseRepo
                    .findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(
                            context.getCompanyId(), siteId, warehouseId, itemId, unit);

            if (existing.isEmpty()) {
                ItemWarehouse created = ItemWarehouse.of(context, siteId, warehouseId, itemId, unit, availableNet);
                created.setOnHand(totalOnHand);
                created.setAllocated(totalAllocated);
                created.setSiteCode(siteCode);
                created.setWarehouseCode(warehouseCode);
                created.setItemCode(itemCode);
                itemWarehouses.add(created);
                log.debug("Created ItemWarehouse for item {} unit {} with onHand: {}, allocated: {}, available: {}",
                        itemId, unit, totalOnHand, totalAllocated, availableNet);
            } else {
                ItemWarehouse primary = existing.get();
                primary.setOnHand(totalOnHand);
                primary.setAllocated(totalAllocated);
                primary.setAvailable(availableNet);
                primary.setSiteCode(siteCode);
                primary.setWarehouseCode(warehouseCode);
                primary.setItemCode(itemCode);
                primary.setUpdateBy(context.getRequester());
                primary.setModifiedDate(context.getRequestTime());
                itemWarehouses.add(primary);
                log.debug("Updated ItemWarehouse for item {} unit {} with onHand: {}, allocated: {}, available: {}",
                        itemId, unit, totalOnHand, totalAllocated, availableNet);
            }
        } else {
            log.debug("Skipping ItemWarehouse creation for item {} unit {} - no data (onHand: {}, allocated: {}, available: {})",
                    itemId, unit, totalOnHand, totalAllocated, availableNet);
        }
    }

    */
/**
     * Tính standard cost cho ItemSite
     *//*

    private void calculateStandardCost(ItemSite itemSite, List<LotWarehouseStatistic> lots, String pricingMethodStr) {
        // Standard cost thường là giá trung bình hoặc giá cuối cùng tùy theo policy
        // Ở đây sử dụng giá trung bình làm standard cost
        List<LotWarehouseStatistic> availableLots = lots.stream()
                .filter(lot -> lot.getAvailable() > 0)
                .collect(Collectors.toList());

        if (!availableLots.isEmpty()) {
            double totalValue = 0.0;
            double totalQuantity = 0.0;

            for (LotWarehouseStatistic lot : availableLots) {
                double unitCost = getUnitCostFromLot(lot);
                double quantity = lot.getAvailable();

                totalValue += unitCost * quantity;
                totalQuantity += quantity;
            }

            if (totalQuantity > 0) {
                double standardCost = totalValue / totalQuantity;
                itemSite.setStandardCost(roundTo2Decimals(standardCost));
            }
        }
    }

    */
/**
     * Làm tròn số đến 2 chữ số thập phân
     *//*

    private double roundTo2Decimals(double value) {
        return BigDecimal.valueOf(value)
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();
    }
}
*/
