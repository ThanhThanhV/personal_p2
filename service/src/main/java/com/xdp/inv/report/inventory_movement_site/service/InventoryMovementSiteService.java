package com.xdp.inv.report.inventory_movement_site.service;

import com.xdp.inv.dto.request.ItemInfo;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.report.inventory_movement_site.dto.InventoryMovementSiteRequest;
import com.xdp.inv.report.inventory_movement_site.dto.InventoryMovementSiteResponse;
import com.xdp.inv.report.inventory_movement_site.dto.InventoryMovementSummaryRequest;
import com.xdp.inv.report.inventory_movement_site.dto.InventoryMovementSummaryResponse;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.inv.repository.ItemSiteHistoryRepo;
import com.xdp.inv.repository.ItemWarehouseHistoryRepo;
import com.xdp.inv.repository.LotHistoryRepo;
import com.xdp.inv.repository.SiteRepo;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.inv.service.report.InventoryReportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryMovementSiteService {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final WarehouseMonthlySummaryRepo monthlySummaryRepo;
    private final ItemWarehouseHistoryRepo historyRepo;
    private final LotHistoryRepo lotHistoryRepo;
    private final ItemSiteHistoryRepo itemSiteHistoryRepo;
    private final ItemRepo itemRepo;
    private final SiteRepo siteRepo;
    private final InventoryReportService inventoryReportService;

    record SiteKey(Long itemId, Long siteId) {}

    @Transactional(readOnly = true)
    public List<InventoryMovementSiteResponse> search(RequestContext ctx, InventoryMovementSiteRequest request) {
        if (request == null) throw new BusinessException(
                ApplicationConstants.ValidationCode.inventory_movement_site_report_request_required);
        if (request.getFromDate() == null) throw new BusinessException(
                ApplicationConstants.ValidationCode.inventory_movement_site_report_from_date_required);
        if (request.getToDate() == null) throw new BusinessException(
                ApplicationConstants.ValidationCode.inventory_movement_site_report_to_date_required);

        Long companyId = ctx.getCompanyId();
        Instant fromInstant = request.getFromDate();
        Instant toInstant = request.getToDate();

        // Step 1 — Resolve filters
        List<Site> allSites = siteRepo.findByCompanyId(companyId);

        List<Long> siteIds = new ArrayList<>();
        if (request.getSiteCodes() != null && !request.getSiteCodes().isEmpty()) {
            allSites.stream()
                    .filter(s -> request.getSiteCodes().contains(s.getCode()))
                    .map(Site::getId)
                    .forEach(siteIds::add);
        }

        List<Long> itemIds = new ArrayList<>();
        if (request.getItemCodes() != null && !request.getItemCodes().isEmpty()) {
            itemRepo.findByCompanyIdAndCodeIn(companyId, new HashSet<>(request.getItemCodes()))
                    .stream().map(Item::getId).forEach(itemIds::add);
        }

        if (siteIds.isEmpty() && itemIds.isEmpty()) {
            return Collections.emptyList();
        }

        boolean siteIdsEmpty = siteIds.isEmpty();
        boolean itemIdsEmpty = itemIds.isEmpty();
        List<Long> safeSiteIds = siteIdsEmpty ? List.of(0L) : siteIds;
        List<Long> safeItemIds = itemIdsEmpty ? List.of(0L) : itemIds;

        // Step 2 — Find lastClosedMonth strictly before fromDate's month
        LocalDate fromLocalDate = fromInstant.atZone(VN_ZONE).toLocalDate();
        LocalDate firstDayOfFromMonth = fromLocalDate.withDayOfMonth(1);
        LocalDate lastClosedMonth = monthlySummaryRepo.findLatestClosedMonthBefore(companyId, firstDayOfFromMonth);

        // Step 3 — summaryMap (opening base) aggregated by (itemId, siteId)
        Map<SiteKey, BigDecimal> summaryMap = new HashMap<>();
        Instant gapStart;

        if (lastClosedMonth != null) {
            // findClosingByMonthWithFilters filters by warehouseIds; pass warehouseIdsEmpty=true to skip warehouse filter
            List<WarehouseMonthlySummary> summaryRows = monthlySummaryRepo.findClosingByMonthWithFilters(
                    companyId, lastClosedMonth,
                    List.of(0L), true,
                    safeItemIds, itemIdsEmpty
            );
            for (WarehouseMonthlySummary s : summaryRows) {
                // Apply site filter if provided
                if (!siteIdsEmpty && !siteIds.contains(s.getSiteId())) continue;
                SiteKey key = new SiteKey(s.getItemId(), s.getSiteId());
                summaryMap.merge(key, s.getClosingQty() != null ? s.getClosingQty() : ZERO, BigDecimal::add);
            }
            gapStart = lastClosedMonth.plusMonths(1).withDayOfMonth(1).atStartOfDay(VN_ZONE).toInstant();
        } else {
            gapStart = Instant.EPOCH;
        }

        // Step 4 — gapMap: net qty from gapStart to fromInstant (exclusive)
        Map<SiteKey, BigDecimal> gapMap = new HashMap<>();
        if (gapStart.isBefore(fromInstant)) {
            List<Object[]> gapRows = historyRepo.findNetQtyBySiteInRange(
                    companyId, gapStart, fromInstant,
                    safeItemIds, itemIdsEmpty,
                    safeSiteIds, siteIdsEmpty
            );
            for (Object[] row : gapRows) {
                SiteKey key = new SiteKey(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
                BigDecimal qty = row[2] != null ? (BigDecimal) row[2] : ZERO;
                gapMap.merge(key, qty, BigDecimal::add);
            }
        }

        // Step 5 — Period inbound/outbound SL
        Map<SiteKey, BigDecimal> inboundSLMap = new HashMap<>();
        Map<SiteKey, BigDecimal> outboundSLMap = new HashMap<>();
        List<Object[]> periodQtyRows = historyRepo.findInboundOutboundQtyBySiteInRange(
                companyId, fromInstant, toInstant,
                safeItemIds, itemIdsEmpty,
                safeSiteIds, siteIdsEmpty
        );
        for (Object[] row : periodQtyRows) {
            SiteKey key = new SiteKey(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            BigDecimal inQty = row[2] != null ? (BigDecimal) row[2] : ZERO;
            BigDecimal outQty = row[3] != null ? (BigDecimal) row[3] : ZERO;
            inboundSLMap.merge(key, inQty, BigDecimal::add);
            outboundSLMap.merge(key, outQty, BigDecimal::add);
        }

        // Step 7 — Master data
        Map<Long, ItemInfo> itemInfoMap = inventoryReportService.fetchItemInfoMap(companyId);
        Map<Long, String> siteNameMap = inventoryReportService.fetchSiteNameMap(companyId);
        Map<Long, String> siteCodeMap = allSites.stream()
                .collect(Collectors.toMap(Site::getId, Site::getCode, (a, b) -> a));

        // Step 8 — Collect all keys and split by pricing method
        Set<SiteKey> allKeys = new HashSet<>();
        allKeys.addAll(summaryMap.keySet());
        allKeys.addAll(gapMap.keySet());
        allKeys.addAll(inboundSLMap.keySet());
        allKeys.addAll(outboundSLMap.keySet());

        if (allKeys.isEmpty()) return Collections.emptyList();

        Set<Long> allItemIds = allKeys.stream().map(SiteKey::itemId).collect(Collectors.toSet());
        Set<Long> allSiteIds = allKeys.stream().map(SiteKey::siteId).collect(Collectors.toSet());
        List<Long> allSiteIdsList = new ArrayList<>(allSiteIds);

        List<Long> averageItemIds = new ArrayList<>();
        List<Long> fifoItemIds = new ArrayList<>();
        for (Long id : allItemIds) {
            ItemInfo info = itemInfoMap.get(id);
            if (info != null && ApplicationConstants.PricingMethod.MOVING_AVERAGE.name().equals(info.getPricingMethod())) {
                averageItemIds.add(id);
            } else {
                fifoItemIds.add(id);
            }
        }

        // Step 9 — GT calculations

        // Period inbound/outbound GT from lot_history (used by both AVERAGE and FIFO)
        Map<SiteKey, BigDecimal> inboundGTMap = new HashMap<>();
        Map<SiteKey, BigDecimal> outboundGTMap = new HashMap<>();
        List<Object[]> periodAmtRows = lotHistoryRepo.findInboundOutboundAmountBySiteInRange(
                companyId, fromInstant, toInstant,
                safeItemIds, itemIdsEmpty,
                safeSiteIds, siteIdsEmpty
        );
        for (Object[] row : periodAmtRows) {
            SiteKey key = new SiteKey(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            BigDecimal inAmt = row[2] != null ? (BigDecimal) row[2] : ZERO;
            BigDecimal outAmt = row[3] != null ? (BigDecimal) row[3] : ZERO;
            inboundGTMap.merge(key, inAmt, BigDecimal::add);
            outboundGTMap.merge(key, outAmt, BigDecimal::add);
        }

        // Step 9a — AVERAGE: WAC at fromInstant (opening) and toInstant (closing)
        Map<String, BigDecimal> wacAtFrom = fetchAvgCost(companyId, fromInstant, averageItemIds, allSiteIdsList);
        Map<String, BigDecimal> wacAtTo = fetchAvgCost(companyId, toInstant, averageItemIds, allSiteIdsList);

        // Step 9b — FIFO: net amount up to fromInstant for opening GT
        Map<SiteKey, BigDecimal> fifoOpeningGTMap = new HashMap<>();
        if (!fifoItemIds.isEmpty()) {
            List<Object[]> fifoOpenRows = lotHistoryRepo.findNetAmountBySiteUpTo(
                    companyId, fromInstant,
                    fifoItemIds, false,
                    safeSiteIds, siteIdsEmpty
            );
            for (Object[] row : fifoOpenRows) {
                SiteKey key = new SiteKey(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
                BigDecimal amt = row[2] != null ? (BigDecimal) row[2] : ZERO;
                fifoOpeningGTMap.put(key, amt);
            }
        }

        // Step 10 — Build result
        List<InventoryMovementSiteResponse> result = new ArrayList<>(allKeys.size());
        for (SiteKey key : allKeys) {
            BigDecimal openingSL = summaryMap.getOrDefault(key, ZERO)
                    .add(gapMap.getOrDefault(key, ZERO));
            BigDecimal slNhap = inboundSLMap.getOrDefault(key, ZERO);
            BigDecimal slXuat = outboundSLMap.getOrDefault(key, ZERO);
            BigDecimal closingSL = openingSL.add(slNhap).subtract(slXuat);

            ItemInfo itemInfo = itemInfoMap.get(key.itemId());
            boolean isAverage = averageItemIds.contains(key.itemId());

            BigDecimal gtNhap = inboundGTMap.getOrDefault(key, ZERO);
            BigDecimal gtXuat = outboundGTMap.getOrDefault(key, ZERO);
            BigDecimal openingGT;
            BigDecimal closingGT;

            if (isAverage) {
                BigDecimal wacFrom = wacAtFrom.getOrDefault(key.itemId() + "_" + key.siteId(), ZERO);
                BigDecimal wacTo = wacAtTo.getOrDefault(key.itemId() + "_" + key.siteId(), ZERO);
                openingGT = openingSL.multiply(wacFrom);
                closingGT = closingSL.multiply(wacTo);
            } else {
                // FIFO: opening GT = net amount from lot_history up to fromInstant
                openingGT = fifoOpeningGTMap.getOrDefault(key, ZERO);
                closingGT = openingGT.add(gtNhap).subtract(gtXuat);
            }

            result.add(InventoryMovementSiteResponse.builder()
                    .itemCode(itemInfo != null ? itemInfo.getCode() : null)
                    .itemName(itemInfo != null ? itemInfo.getName() : null)
                    .unitName(itemInfo != null ? itemInfo.getUnitName() : null)
                    .itemGroup(itemInfo != null ? itemInfo.getGoodsGroupName() : null)
                    .itemType(itemInfo != null ? itemInfo.getGoodsTypeName() : null)
                    .siteCode(siteCodeMap.get(key.siteId()))
                    .siteName(siteNameMap.get(key.siteId()))
                    .slTonDau(openingSL)
                    .gtTonDau(openingGT)
                    .slNhapTk(slNhap)
                    .gtNhapTk(gtNhap)
                    .slXuatTk(slXuat)
                    .gtXuatTk(gtXuat)
                    .slTonCuoi(closingSL)
                    .gtTonCuoi(closingGT)
                    .build());
        }

        result.sort(Comparator.comparing(InventoryMovementSiteResponse::getItemCode,
                Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    /**
     * Tổng hợp xuất nhập tồn gộp tất cả site theo item.
     * Fetch toàn bộ siteIds của company trước để đảm bảo search() không bị early-exit
     * khi siteCodes không được truyền lên từ request.
     */
    public List<InventoryMovementSummaryResponse> summarize(RequestContext ctx, InventoryMovementSummaryRequest request) {
        if (request == null) throw new BusinessException(
                ApplicationConstants.ValidationCode.inventory_movement_summary_report_request_required);
        if (request.getFromDate() == null) throw new BusinessException(
                ApplicationConstants.ValidationCode.inventory_movement_summary_report_from_date_required);
        if (request.getToDate() == null) throw new BusinessException(
                ApplicationConstants.ValidationCode.inventory_movement_summary_report_to_date_required);

        Long companyId = ctx.getCompanyId();

        // Lấy tất cả site codes của company, truyền vào search() thay cho siteCodes từ request
        List<String> allSiteCodes = siteRepo.findByCompanyId(companyId).stream()
                .map(Site::getCode)
                .collect(Collectors.toList());

        InventoryMovementSiteRequest internalRequest = new InventoryMovementSiteRequest();
        internalRequest.setFromDate(request.getFromDate());
        internalRequest.setToDate(request.getToDate());
        internalRequest.setSiteCodes(allSiteCodes);
        internalRequest.setItemCodes(request.getItemCodes());

        List<InventoryMovementSiteResponse> siteRows = search(ctx, internalRequest);

        // Aggregate theo itemCode — SUM tất cả SL/GT fields qua các site
        Map<String, InventoryMovementSummaryResponse> grouped = new LinkedHashMap<>();
        for (InventoryMovementSiteResponse row : siteRows) {
            String itemCode = row.getItemCode() != null ? row.getItemCode() : "";
            InventoryMovementSummaryResponse summary = grouped.computeIfAbsent(itemCode, k ->
                    InventoryMovementSummaryResponse.builder()
                            .itemCode(row.getItemCode())
                            .itemName(row.getItemName())
                            .unitName(row.getUnitName())
                            .itemGroup(row.getItemGroup())
                            .itemType(row.getItemType())
                            .slTonDau(BigDecimal.ZERO)
                            .gtTonDau(BigDecimal.ZERO)
                            .slNhapTk(BigDecimal.ZERO)
                            .gtNhapTk(BigDecimal.ZERO)
                            .slXuatTk(BigDecimal.ZERO)
                            .gtXuatTk(BigDecimal.ZERO)
                            .slTonCuoi(BigDecimal.ZERO)
                            .gtTonCuoi(BigDecimal.ZERO)
                            .build()
            );
            summary.setSlTonDau(summary.getSlTonDau().add(orZero(row.getSlTonDau())));
            summary.setGtTonDau(summary.getGtTonDau().add(orZero(row.getGtTonDau())));
            summary.setSlNhapTk(summary.getSlNhapTk().add(orZero(row.getSlNhapTk())));
            summary.setGtNhapTk(summary.getGtNhapTk().add(orZero(row.getGtNhapTk())));
            summary.setSlXuatTk(summary.getSlXuatTk().add(orZero(row.getSlXuatTk())));
            summary.setGtXuatTk(summary.getGtXuatTk().add(orZero(row.getGtXuatTk())));
            summary.setSlTonCuoi(summary.getSlTonCuoi().add(orZero(row.getSlTonCuoi())));
            summary.setGtTonCuoi(summary.getGtTonCuoi().add(orZero(row.getGtTonCuoi())));
        }

        return new ArrayList<>(grouped.values());
    }

    private static BigDecimal orZero(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }

    private Map<String, BigDecimal> fetchAvgCost(Long companyId, Instant asOf,
                                                   List<Long> itemIds, List<Long> siteIds) {
        if (itemIds.isEmpty()) return Collections.emptyMap();
        boolean siteIdsEmpty = siteIds.isEmpty();
        List<Long> safeSiteIds = siteIdsEmpty ? List.of(0L) : siteIds;

        return itemSiteHistoryRepo.findLatestAverageCostsBefore(
                        companyId, asOf,
                        itemIds, false,
                        safeSiteIds, siteIdsEmpty
                ).stream()
                .filter(row -> row[0] != null && row[1] != null && row[2] != null)
                .collect(Collectors.toMap(
                        row -> ((Number) row[0]).longValue() + "_" + ((Number) row[1]).longValue(),
                        row -> (BigDecimal) row[2],
                        (a, b) -> a
                ));
    }
}
