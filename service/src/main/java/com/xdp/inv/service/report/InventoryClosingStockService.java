package com.xdp.inv.service.report;

import com.xdp.inv.dto.report.filter.InventoryReportFilter;
import com.xdp.inv.dto.report.response.InventoryClosingStockResponse;
import com.xdp.inv.dto.request.ItemInfo;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.repository.ItemSiteHistoryRepo;
import com.xdp.inv.repository.ItemWarehouseHistoryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Deprecated(forRemoval = true)
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryClosingStockService {

    private final MdInventoryCatalog mdCatalog;

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final ItemWarehouseHistoryRepo itemWarehouseHistoryRepo;
    private final ItemSiteHistoryRepo itemSiteHistoryRepo;

    private final InventoryReportService inventoryReportService;

    @Transactional(readOnly = true)
    public List<InventoryClosingStockResponse> report(Long companyId, InventoryReportFilter search) {
        // fromDate = startDate (Instant); nếu null → tồn hiện tại
        Instant asOf = search.getStartDate() != null ? search.getStartDate() : Instant.now();

        List<Long> warehouseIds = resolveWarehouseCodes(companyId, search.getWarehouseCodes());
        List<Long> itemIds = resolveItemCodes(companyId, search.getItemCodes());

        // Mã đã lọc nhưng MD không tìm thấy phải trả rỗng, không biến thành lấy toàn bộ công ty.
        if (search.getItemCodes() != null && !search.getItemCodes().isEmpty() && itemIds.isEmpty()
                ||
                search.getWarehouseCodes() != null && !search.getWarehouseCodes().isEmpty() && warehouseIds.isEmpty()) {
            return Collections.emptyList();
        }

        boolean itemIdsEmpty = itemIds.isEmpty();
        boolean warehouseIdsEmpty = warehouseIds.isEmpty();
        List<Long> safeWarehouseIds = warehouseIdsEmpty ? List.of(0L) : warehouseIds;
        List<Long> safeItemIds = itemIdsEmpty ? List.of(0L) : itemIds;

        // Query 1: on_hand tại asOf per (item, site, warehouse)
        List<Object[]> onHandRows = itemWarehouseHistoryRepo.findOnHandSnapshotBefore(
                companyId, asOf,
                safeItemIds, itemIdsEmpty,
                List.of(0L), true,   // siteIds: lấy tất cả site
                safeWarehouseIds, warehouseIdsEmpty
        );

        if (onHandRows.isEmpty()) return Collections.emptyList();

        // Collect unique IDs từ kết quả để batch query
        Set<Long> resultItemIds = new HashSet<>();
        Set<Long> resultSiteIds = new HashSet<>();
        Set<Long> resultWarehouseIds = new HashSet<>();
        for (Object[] row : onHandRows) {
            resultItemIds.add(((Number) row[0]).longValue());
            resultSiteIds.add(((Number) row[1]).longValue());
            resultWarehouseIds.add(((Number) row[2]).longValue());
        }

        // Master data
        Map<Long, ItemInfo> itemInfoMap = inventoryReportService.fetchItemInfoMap(companyId);
        Map<Long, String> siteNameMap = inventoryReportService.fetchSiteNameMap(companyId);
        Map<Long, String> warehouseNameMap = inventoryReportService.fetchWarehouseNameMap(companyId);
        Map<Long, String> warehouseCodeMap = fetchWarehouseCodeMap(companyId);
        Map<Long, String> siteCodeMap = fetchSiteCodeMap(companyId);

        // Split by pricingMethod
        List<Long> averageItemIds = new ArrayList<>();
        List<Long> fifoItemIds = new ArrayList<>();
        for (Long id : resultItemIds) {
            ItemInfo info = itemInfoMap.get(id);
            if (info != null && ApplicationConstants.PricingMethod.MOVING_AVERAGE.name().equals(info.getPricingMethod())) {
                averageItemIds.add(id);
            } else {
                fifoItemIds.add(id);
            }
        }

        List<Long> resultSiteIdsList = new ArrayList<>(resultSiteIds);
        List<Long> resultWarehouseIdsList = new ArrayList<>(resultWarehouseIds);

        // AVERAGE: WAC tại asOf từ item_site_history (không phải WAC hiện tại)
        Map<String, BigDecimal> avgCostMap = Collections.emptyMap();
        if (!averageItemIds.isEmpty()) {
            boolean siteIdsEmpty = resultSiteIdsList.isEmpty();
            avgCostMap = itemSiteHistoryRepo.findLatestAverageCostsBefore(
                            companyId, asOf,
                            averageItemIds, false,
                            siteIdsEmpty ? List.of(0L) : resultSiteIdsList, siteIdsEmpty
                    ).stream()
                    .filter(row -> row[0] != null && row[1] != null && row[2] != null)
                    .collect(Collectors.toMap(
                            row -> ((Number) row[0]).longValue() + "_" + ((Number) row[1]).longValue(),
                            row -> (BigDecimal) row[2],
                            (a, b) -> a
                    ));
        }

        // FIFO: net amount từ lot_history (SUM INCREASE - DECREASE) đến asOf, group by (item, site, warehouse)
        Map<String, BigDecimal> fifoNetAmountMap = Collections.emptyMap();
        if (!fifoItemIds.isEmpty()) {
            boolean whIdsEmpty = resultWarehouseIdsList.isEmpty();
            List<Object[]> fifoRows = itemWarehouseHistoryRepo.findNetAmountUpTo(
                    companyId, asOf,
                    fifoItemIds, false,
                    whIdsEmpty ? List.of(0L) : resultWarehouseIdsList, whIdsEmpty
            );
            fifoNetAmountMap = new HashMap<>(fifoRows.size());
            for (Object[] row : fifoRows) {
                String key = ((Number) row[0]).longValue() + "_" + ((Number) row[1]).longValue()
                        + "_" + ((Number) row[2]).longValue();
                BigDecimal amt = row[3] != null ? (BigDecimal) row[3] : BigDecimal.ZERO;
                ((HashMap<String, BigDecimal>) fifoNetAmountMap).put(key, amt);
            }
        }

        // Build result
        List<InventoryClosingStockResponse> rows = new ArrayList<>(onHandRows.size());
        for (Object[] row : onHandRows) {
            Long itemId = ((Number) row[0]).longValue();
            Long siteId = ((Number) row[1]).longValue();
            Long warehouseId = ((Number) row[2]).longValue();
            BigDecimal slTonCuoi = row[3] != null ? (BigDecimal) row[3] : BigDecimal.ZERO;

            ItemInfo itemInfo = itemInfoMap.get(itemId);
            boolean isAverage = averageItemIds.contains(itemId);

            BigDecimal gtTonCuoi;
            BigDecimal avgCost;
            if (isAverage) {
                avgCost = avgCostMap.getOrDefault(itemId + "_" + siteId, BigDecimal.ZERO);
                gtTonCuoi = slTonCuoi.multiply(avgCost);
            } else {
                gtTonCuoi = fifoNetAmountMap.getOrDefault(
                        itemId + "_" + siteId + "_" + warehouseId, BigDecimal.ZERO);
                avgCost = slTonCuoi.compareTo(BigDecimal.ZERO) != 0
                        ? gtTonCuoi.divide(slTonCuoi, 6, java.math.RoundingMode.HALF_UP)
                        : BigDecimal.ZERO;
            }

            rows.add(InventoryClosingStockResponse.builder()
                    .itemCode(itemInfo != null ? itemInfo.getCode() : null)
                    .itemName(itemInfo != null ? itemInfo.getName() : null)
                    .unitName(itemInfo != null ? itemInfo.getUnitName() : null)
                    .itemGroup(itemInfo != null ? itemInfo.getGoodsGroupName() : null)
                    .itemType(itemInfo != null ? itemInfo.getGoodsTypeName() : null)
                    .siteCode(siteCodeMap.get(siteId))
                    .siteName(siteNameMap.get(siteId))
                    .warehouseCode(warehouseCodeMap.get(warehouseId))
                    .warehouseName(warehouseNameMap.get(warehouseId))
                    .slTonCuoi(slTonCuoi)
                    .gtTonCuoi(gtTonCuoi)
                    .averageCost(avgCost)
                    .build());
        }

        rows.sort(Comparator.comparing(InventoryClosingStockResponse::getItemCode,
                Comparator.nullsLast(Comparator.naturalOrder())));
        return rows;
    }

    private List<Long> resolveWarehouseCodes(Long companyId, List<String> codes) {
        if (codes == null || codes.isEmpty()) return Collections.emptyList();
        try (Stream<WarehouseDTO> stream = mdCatalog.warehousesByCodes(RequestContext.of(companyId, "system"), new HashSet<>(codes)).values().stream()) {
            return stream.map(WarehouseDTO::getId).collect(Collectors.toList());
        }
    }

    private List<Long> resolveItemCodes(Long companyId, List<String> codes) {
        if (codes == null || codes.isEmpty()) return Collections.emptyList();
        return mdCatalog.itemsByCodes(RequestContext.of(companyId, "system"), new HashSet<>(codes)).values()
                .stream().map(ItemDTO::getId).collect(Collectors.toList());
    }

    private Map<Long, String> fetchWarehouseCodeMap(Long companyId) {
        return mdCatalog.allWarehouses(RequestContext.of(companyId, "system")).stream()
                .collect(Collectors.toMap(WarehouseDTO::getId, WarehouseDTO::getCode, (a, b) -> a));
    }

    private Map<Long, String> fetchSiteCodeMap(Long companyId) {
        return mdCatalog.allSites(RequestContext.of(companyId, "system")).stream()
                .collect(Collectors.toMap(SiteDTO::getId, SiteDTO::getCode, (a, b) -> a));
    }
}
