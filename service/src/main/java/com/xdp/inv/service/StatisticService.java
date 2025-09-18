package com.xdp.inv.service;

import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.dto.response.LotWarehouseStatistic;
import com.xdp.inv.model.ItemSite;
import com.xdp.inv.model.ItemWareHouse;
import com.xdp.inv.repository.ItemSiteRepo;
import com.xdp.inv.repository.ItemWarehouseRepo;
import com.xdp.inv.repository.LotMasterRepo;
import com.xdp.inv.utils.ApplicationConstants;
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


    @Transactional
    public void createStatisticWarehouse(RequestContext context, Long siteId, Long warehouseId) {
        log.info("Starting warehouse statistics for siteId: {}, warehouseId: {}", siteId, warehouseId);
        // Lấy tất cả lot active và group theo itemId và unit
        Map<String, List<LotWarehouseStatistic>> lotGroupedByItemAndUnit = lotMasterRepo
                .getAllLotActive(context.getCompanyId(), siteId, warehouseId)
                .collect(Collectors.groupingBy(lot -> lot.getItemId() + "_" + lot.getUnit()));

        List<ItemWareHouse> itemWareHouses = new ArrayList<>();
        List<ItemSite> itemSites = new ArrayList<>();
        // Xử lý từng item-unit combination
        lotGroupedByItemAndUnit.forEach((itemUnitKey, lots) -> {
            try {
                Long itemId = lots.get(0).getItemId();
                String unit = lots.get(0).getUnit();
                
                // Tạo ItemWareHouse tổng hợp cho item-unit (group theo type)
                createAggregatedItemWareHouse(context, siteId, warehouseId, itemId, unit, lots, itemWareHouses);
                // Tính toán và tạo/cập nhật ItemSite cho từng unit
                ItemSite itemSite = calculateAndUpdateItemSite(context, siteId, itemId, unit, lots);
                if (itemSite != null) {
                    itemSites.add(itemSite);
                }
            } catch (Exception e) {
                log.error("Error processing item-unit combination {}: {}", itemUnitKey, e.getMessage(), e);
            }
        });
        // Lưu dữ liệu
        if (!itemWareHouses.isEmpty()) {
            itemWarehouseRepo.saveAll(itemWareHouses);
            log.info("Saved {} ItemWareHouse records", itemWareHouses.size());
        }

        if (!itemSites.isEmpty()) {
            itemSiteRepo.saveAll(itemSites);
            log.info("Saved {} ItemSite records", itemSites.size());
        }

        log.info("Completed warehouse statistics for siteId: {}, warehouseId: {}", siteId, warehouseId);
    }

    /**
     * Tạo thống kê kho lưu trữ cho tất cả warehouse trong site
     */
    @Transactional
    public void createStatisticWarehouseForSite(RequestContext context, Long siteId) {
        log.info("Starting warehouse statistics for entire site: {}", siteId);
        
        // TODO: Implement logic để lấy tất cả warehouse trong site
        // Có thể sử dụng WarehouseService hoặc WarehouseRepo để lấy danh sách warehouse
        // Sau đó gọi createStatisticWarehouse cho từng warehouse
        
        log.info("Completed warehouse statistics for site: {}", siteId);
    }

    /**
     * Tạo thống kê kho lưu trữ cho toàn bộ hệ thống
     */
    @Transactional
    public void createStatisticWarehouseForAll(RequestContext context) {
        log.info("Starting warehouse statistics for entire system");
        
        // TODO: Implement logic để lấy tất cả site và warehouse
        // Có thể sử dụng SiteService và WarehouseService để lấy danh sách
        // Sau đó gọi createStatisticWarehouse cho từng cặp site-warehouse
        
        log.info("Completed warehouse statistics for entire system");
    }

    /**
     * Lấy thông tin thống kê kho lưu trữ cho site và warehouse cụ thể
     */
    public Map<String, Object> getWarehouseStatistic(RequestContext context, Long siteId, Long warehouseId) {
        log.info("Getting warehouse statistics for siteId: {}, warehouseId: {}", siteId, warehouseId);
        
        // TODO: Implement logic để lấy thông tin thống kê từ ItemWareHouse và ItemSite
        // Có thể tạo DTO response để trả về thông tin tổng hợp
        
        return Map.of(
            "siteId", siteId,
            "warehouseId", warehouseId,
            "message", "Thống kê kho lưu trữ",
            "timestamp", System.currentTimeMillis()
        );
    }

    /**
     * Lấy thông tin thống kê kho lưu trữ cho toàn bộ site
     */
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

    /**
     * Tính toán và cập nhật ItemSite dựa trên các lot của item-unit
     */
    private ItemSite calculateAndUpdateItemSite(RequestContext context, Long siteId, Long itemId, String unit, List<LotWarehouseStatistic> lots) {
        if (lots.isEmpty()) {
            return null;
        }
        // Lấy ItemSite hiện tại hoặc tạo mới cho item-unit combination
        ItemSite itemSite = itemSiteRepo.findByCompanyIdAndSiteIdAndItemIdAndUnit(context.getCompanyId(), siteId, itemId, unit)
                .orElse(ItemSite.of(context, siteId, itemId, unit));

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

    /**
     * Tính toán số lượng tổng hợp cho ItemSite dựa trên type của lot
     */
    private void calculateQuantities(ItemSite itemSite, List<LotWarehouseStatistic> lots) {
        // Tính tổng available (onHand) - tất cả lot có available > 0
        double totalAvailable = lots.stream()
                .filter(lot -> lot.getAvailable() > 0)
                .mapToDouble(LotWarehouseStatistic::getAvailable)
                .sum();

        // Tính tổng onPO - các lot có type = "po"
        double totalOnPO = lots.stream()
                .filter(lot -> "po".equalsIgnoreCase(lot.getType()) && lot.getAvailable() > 0)
                .mapToDouble(LotWarehouseStatistic::getAvailable)
                .sum();

        // Tính tổng onSO - các lot có type = "so"
        double totalOnSO = lots.stream()
                .filter(lot -> "so".equalsIgnoreCase(lot.getType()) && lot.getAvailable() > 0)
                .mapToDouble(LotWarehouseStatistic::getAvailable)
                .sum();

        // Log thông tin để debug
        log.debug("Item {} - Available: {}, OnPO: {}, OnSO: {}", 
                itemSite.getItemId(), totalAvailable, totalOnPO, totalOnSO);

        // Tính tổng cho các type khác (nếu có)
        Map<String, Double> otherTypes = lots.stream()
                .filter(lot -> lot.getAvailable() > 0)
                .filter(lot -> !"po".equalsIgnoreCase(lot.getType()) && !"so".equalsIgnoreCase(lot.getType()))
                .collect(Collectors.groupingBy(
                        LotWarehouseStatistic::getType,
                        Collectors.summingDouble(LotWarehouseStatistic::getAvailable)
                ));

        itemSite.setAvailable(totalAvailable);

        // Set type dựa trên type phổ biến nhất trong lots
        String mostCommonType = lots.stream()
                .filter(lot -> lot.getAvailable() > 0)
                .collect(Collectors.groupingBy(LotWarehouseStatistic::getType, Collectors.counting()))
                .entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse("available");
        itemSite.setType(mostCommonType);
        
        // Log các type khác để debug
        if (!otherTypes.isEmpty()) {
            log.debug("Found other types for item {}: {}", itemSite.getItemId(), otherTypes);
        }
    }

    /**
     * Tính toán các loại giá cho ItemSite dựa trên pricing method
     */
    private void calculateCosts(ItemSite itemSite, List<LotWarehouseStatistic> lots, ApplicationConstants.PricingMethod pricingMethod) {
        switch (pricingMethod) {
            case ApplicationConstants.PricingMethod.AVERAGE:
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

    /**
     * Tính giá trung bình (AVERAGE)
     */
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

    /**
     * Tính giá FIFO (First In, First Out)
     */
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

    /**
     * Tính giá LIFO (Last In, First Out)
     */
    private void calculateLIFOCost(ItemSite itemSite, List<LotWarehouseStatistic> lots) {
        // Lọc các lot có available > 0 (đã được sắp xếp theo createDate asc trong query)
        List<LotWarehouseStatistic> availableLots = lots.stream().filter(lot -> lot.getAvailable() > 0).toList();
        if (!availableLots.isEmpty()) {
            // Lấy lot cuối cùng (LIFO) - lot mới nhất
            double unitCost = getUnitCostFromLot(availableLots.get(availableLots.size() - 1));
            itemSite.setLastCost(roundTo2Decimals(unitCost));
        }
    }

    /**
     * Tính giá theo ngày (DATE)
     */
    private void calculateDateCost(ItemSite itemSite, List<LotWarehouseStatistic> lots) {
        // Tương tự FIFO nhưng sắp xếp theo ngày
        calculateFIFOCost(itemSite, lots);
    }

    /**
     * Tính giá theo lot (LOT)
     */
    private void calculateLotCost(ItemSite itemSite, List<LotWarehouseStatistic> lots) {
        // Sử dụng giá trung bình của tất cả lot
        calculateAverageCost(itemSite, lots);
    }

    /**
     * Lấy unit cost từ lot
     */
    private double getUnitCostFromLot(LotWarehouseStatistic lot) {
        return lot.getUnitCost() != null ? lot.getUnitCost() : 0.0;
    }

    /**
     * Tạo ItemWareHouse tổng hợp theo loại từ type của lot
     * Mỗi item-unit sẽ có 1 record ItemWareHouse cho mỗi type, tổng hợp số lượng từ tất cả lot cùng type và unit
     */
    private void createAggregatedItemWareHouse(RequestContext context, Long siteId, Long warehouseId,
                                                Long itemId, String unit, List<LotWarehouseStatistic> lots,
                                                List<ItemWareHouse> itemWareHouses) {
        // Group lots theo type và tổng hợp số lượng
        Map<String, Double> totalByType = lots.stream()
                .filter(lot -> lot.getAvailable() != null && lot.getAvailable() > 0)
                .collect(Collectors.groupingBy(
                        LotWarehouseStatistic::getType,
                        Collectors.summingDouble(LotWarehouseStatistic::getAvailable)
                ));

        // Lấy tất cả record hiện có cho item-unit này
        List<ItemWareHouse> existingRecords = itemWarehouseRepo
                .findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnit(
                        context.getCompanyId(), siteId, warehouseId, itemId, unit);

        // Track id các record đã xử lý để biết cái nào cần inactive
        java.util.Set<Long> processedRecordIds = new java.util.HashSet<>();

        // Tạo hoặc cập nhật ItemWareHouse cho từng type với số lượng đã tổng hợp
        totalByType.forEach((type, totalOfType) -> {
            if (totalOfType != null && totalOfType > 0) {
                // Tìm record hiện có cho type này
                Optional<ItemWareHouse> existingRecord = itemWarehouseRepo
                        .findByCompanyIdAndSiteIdAndWarehouseIdAndItemIdAndUnitAndType(
                                context.getCompanyId(), siteId, warehouseId, itemId, unit, type);

                // Xác định các trường onHand, allocated và available theo type
                double onHandQty = 0.0;
                double allocatedQty = 0.0;
                double availableNet = 0.0;

                if ("so".equalsIgnoreCase(type)) {
                    // Đơn hàng bán: coi như giữ chỗ (allocated) -> available âm để khi SUM ra onHand - allocated
                    allocatedQty = totalOfType;
                    onHandQty = 0.0;
                    availableNet = -allocatedQty;
                } else if ("available".equalsIgnoreCase(type)) {
                    // Hàng đang có thực tế trên kệ
                    onHandQty = totalOfType;
                    allocatedQty = 0.0;
                    availableNet = onHandQty;
                } else {
                    // Các loại khác (ví dụ: po - hàng đang về) không tham gia vào available ròng
                    onHandQty = 0.0;
                    allocatedQty = 0.0;
                    availableNet = 0.0;
                }

                ItemWareHouse itemWareHouse;
                if (existingRecord.isPresent()) {
                    // Cập nhật record hiện có
                    itemWareHouse = existingRecord.get();
                    itemWareHouse.setOnHand(onHandQty);
                    itemWareHouse.setAllocated(allocatedQty);
                    itemWareHouse.setAvailable(availableNet);
                    itemWareHouse.setUpdateBy(context.getRequester());
                    itemWareHouse.setModifiedDate(context.getRequestTime());
                    processedRecordIds.add(itemWareHouse.getId());
                    log.debug("Updated ItemWareHouse for item {} unit {} type {} with onHand: {}, allocated: {}, available: {}",
                            itemId, unit, type, onHandQty, allocatedQty, availableNet);
                } else {
                    // Tạo record mới
                    itemWareHouse = ItemWareHouse.of(context, siteId, warehouseId, itemId, unit, type, availableNet);
                    itemWareHouse.setOnHand(onHandQty);
                    itemWareHouse.setAllocated(allocatedQty);
                    log.debug("Created ItemWareHouse for item {} unit {} type {} with onHand: {}, allocated: {}, available: {}",
                            itemId, unit, type, onHandQty, allocatedQty, availableNet);
                }
                itemWareHouses.add(itemWareHouse);
            }
        });
        
        // Đánh dấu inactive cho các record hiện có nhưng không được xử lý ở trên
        for (ItemWareHouse record : existingRecords) {
            if (!processedRecordIds.contains(record.getId())) {
                record.setStatus(0); // Mark as inactive
                record.setUpdateBy(context.getRequester());
                record.setModifiedDate(context.getRequestTime());
                itemWareHouses.add(record);
                log.debug("Marked ItemWareHouse as inactive for item {} unit {}", itemId, unit);
            }
        }
    }

    /**
     * Tính standard cost cho ItemSite
     */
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

    /**
     * Làm tròn số đến 2 chữ số thập phân
     */
    private double roundTo2Decimals(double value) {
        return BigDecimal.valueOf(value)
                .setScale(2, RoundingMode.HALF_UP)
                .doubleValue();
    }
}
