package com.xdp.inv.report.closing_stock.service;

import com.xdp.inv.dto.request.ItemInfo;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.PricingPeriodBalance;
import com.xdp.inv.model.Site;
import com.xdp.inv.model.Warehouse;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.report.closing_stock.dto.ClosingStockV2Request;
import com.xdp.inv.report.closing_stock.dto.ClosingStockV2Response;
import com.xdp.inv.repository.*;
import com.xdp.inv.service.report.InventoryReportService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

// /closing-stock: lượng checkpoint+gap+kỳ theo hàng+site; giá PricingPeriodBalance SITE tháng toDate.
// Ví dụ /closing-stock: checkpoint 4 cái + gap 2 + kỳ nhập 1 - xuất 2 = cuối 5 cái.
// Giá SITE tháng toDate=14/cái từ PricingPeriodBalance: tiền cuối=5×14=70; thiếu giá thì tiền=0.
// Filter kho không áp dụng đường này; /closing-stock-test cộng tiền history, không dùng giá tháng để nhân lại.
// /closing-stock-test: lượng/tiền từ checkpoint+net history theo hàng+site+kho; giá=tiền/lượng.
// Thiếu checkpoint đường test không dựng gap; lượng 0 thì giá 0, còn lại scale 6 HALF_UP.
@Slf4j
@Service
@RequiredArgsConstructor
public class ClosingStockV2Service {

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final WarehouseMonthlySummaryRepo monthlySummaryRepo;
    private final ItemWarehouseHistoryRepo historyRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final PricingPeriodBalanceRepo pricingPeriodBalanceRepo;
    private final ItemRepo itemRepo;
    private final WarehouseRepo warehouseRepo;
    private final SiteRepo siteRepo;
    private final InventoryReportService inventoryReportService;

    record Key(
            Long itemId,

            Long siteId,

            Long warehouseId
    ) {}

    record SiteKey(
            Long itemId,

            Long siteId
    ) {}

    // /closing-stock — logic mới: SL từ inv_transaction, avgCost từ PricingPeriodBalance
    // Đường /closing-stock: tính lượng theo hàng+site từ checkpoint+gap+kỳ; chuyển khác site cộng riêng. Tiền
    // cuối=lượng cuối×giá PricingPeriodBalance SITE của tháng toDate; thiếu giá dùng 0, không lọc kho.
    @Transactional(readOnly = true)
    public List<ClosingStockV2Response> searchByInvTx(
            RequestContext ctx, ClosingStockV2Request request) {
        if (request == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.closing_stock_v2_report_request_required);
        if (request.getFromDate() == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.closing_stock_v2_report_from_date_required);
        if (request.getToDate() == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.closing_stock_v2_report_to_date_required);

        Long companyId = ctx.getCompanyId();
        Instant fromInstant = request.getFromDate();
        Instant toInstant = request.getToDate();

        List<Site> allSites = siteRepo.findByCompanyId(companyId);

        List<Long> siteIds = new ArrayList<>();
        if (request.getSiteIds() != null) siteIds.addAll(request.getSiteIds());
        if (request.getSiteCodes() != null && !request.getSiteCodes().isEmpty()) {
            allSites.stream()
                    .filter(s -> request.getSiteCodes().contains(s.getCode()))
                    .map(Site::getId)
                    .forEach(siteIds::add);
        }
        siteIds = siteIds.stream().distinct().collect(Collectors.toList());

        List<Long> itemIds = resolveItemIds(companyId, request);

        boolean siteIdsEmpty = siteIds.isEmpty();
        boolean itemIdsEmpty = itemIds.isEmpty();
        if (siteIdsEmpty && itemIdsEmpty) return Collections.emptyList();

        List<Long> safeSiteIds = siteIdsEmpty ? List.of(0L) : siteIds;
        List<Long> safeItemIds = itemIdsEmpty ? List.of(0L) : itemIds;

        // Tháng chốt liền trước fromDate
        LocalDate fromLocalDate = fromInstant.atZone(VN_ZONE).toLocalDate();
        LocalDate firstDayOfFromMonth = fromLocalDate.withDayOfMonth(1);
        LocalDate previousMonth = firstDayOfFromMonth.minusMonths(1);
        LocalDate lastClosedMonth =
                monthlySummaryRepo.findLatestClosedMonthBefore(companyId, firstDayOfFromMonth);
        if (lastClosedMonth != null && !lastClosedMonth.equals(previousMonth))
            lastClosedMonth = null;

        // Opening SL từ warehouse_monthly_summary (group by itemId, siteId — bỏ warehouse)
        Map<SiteKey, BigDecimal> summaryQtyMap = new HashMap<>();
        Instant gapStart = firstDayOfFromMonth.atStartOfDay(VN_ZONE).toInstant();

        if (lastClosedMonth != null) {
            List<WarehouseMonthlySummary> summaryRows =
                    monthlySummaryRepo.findClosingByMonthWithFilters(
                            companyId,
                            lastClosedMonth,
                            List.of(0L),
                            true,
                            safeItemIds,
                            itemIdsEmpty);
            for (WarehouseMonthlySummary s : summaryRows) {
                if (!siteIdsEmpty && !siteIds.contains(s.getSiteId())) continue;
                SiteKey key = new SiteKey(s.getItemId(), s.getSiteId());
                summaryQtyMap.merge(
                        key,
                        s.getClosingQty() != null ? s.getClosingQty() : BigDecimal.ZERO,
                        BigDecimal::add);
            }
        }

        // Gap + Period SL từ inv_transaction và lot_transaction (1 query mỗi loại)
        Map<SiteKey, BigDecimal> gapQtyMap = new HashMap<>();
        Map<SiteKey, BigDecimal> periodQtyMap = new HashMap<>();

        for (Object[] row :
                invTransactionRepo.findGapAndPeriodBySiteInRange(
                        companyId,
                        gapStart,
                        fromInstant,
                        toInstant,
                        safeItemIds,
                        itemIdsEmpty,
                        safeSiteIds,
                        siteIdsEmpty,
                        TransactionType.INBOUND_TYPES,
                        TransactionType.OUTBOUND_TYPES,
                        TransactionType.TRANSFER_TYPES)) {
            SiteKey key = new SiteKey(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            BigDecimal gapNet = row[2] != null ? (BigDecimal) row[2] : BigDecimal.ZERO;
            BigDecimal periodIn = row[4] != null ? (BigDecimal) row[4] : BigDecimal.ZERO;
            BigDecimal periodOut = row[6] != null ? (BigDecimal) row[6] : BigDecimal.ZERO;
            gapQtyMap.merge(key, gapNet, BigDecimal::add);
            periodQtyMap.merge(key, periodIn.subtract(periodOut), BigDecimal::add);
        }

        for (Object[] row :
                lotTransactionRepo.findTransferDiffSiteGapAndPeriod(
                        companyId,
                        gapStart,
                        fromInstant,
                        toInstant,
                        safeItemIds,
                        itemIdsEmpty,
                        safeSiteIds,
                        siteIdsEmpty,
                        TransactionType.TRANSFER_TYPES)) {
            SiteKey key = new SiteKey(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            BigDecimal gapNet =
                    (row[2] != null ? (BigDecimal) row[2] : BigDecimal.ZERO)
                            .subtract(row[4] != null ? (BigDecimal) row[4] : BigDecimal.ZERO);
            BigDecimal periodNet =
                    (row[6] != null ? (BigDecimal) row[6] : BigDecimal.ZERO)
                            .subtract(row[8] != null ? (BigDecimal) row[8] : BigDecimal.ZERO);
            gapQtyMap.merge(key, gapNet, BigDecimal::add);
            periodQtyMap.merge(key, periodNet, BigDecimal::add);
        }

        Set<SiteKey> allKeys = new HashSet<>();
        allKeys.addAll(summaryQtyMap.keySet());
        allKeys.addAll(gapQtyMap.keySet());
        allKeys.addAll(periodQtyMap.keySet());
        if (allKeys.isEmpty()) return Collections.emptyList();

        // avgCost từ PricingPeriodBalance level=SITE tháng toDate
        String toPeriod = toInstant.atZone(VN_ZONE).format(DateTimeFormatter.ofPattern("yyyy-MM"));
        Map<Long, Map<Long, BigDecimal>> avgCostMap = new HashMap<>();
        for (PricingPeriodBalance pb :
                pricingPeriodBalanceRepo.findByPeriodAndCompanyIdAndLevel(
                        toPeriod, companyId, "SITE")) {
            if (pb.getAverageCost() != null) {
                avgCostMap
                        .computeIfAbsent(pb.getItemId(), k -> new HashMap<>())
                        .put(pb.getSiteId(), pb.getAverageCost());
            }
        }

        // Set<Long> neededItemIds = allKeys.stream().map(SiteKey::itemId).collect(Collectors.toSet());
        Map<Long, ItemInfo> itemInfoMap = inventoryReportService.fetchItemInfoMap(companyId);
        Map<Long, String> siteCodeMap =
                allSites.stream()
                        .collect(Collectors.toMap(Site::getId, Site::getCode, (a, b) -> a));
        Map<Long, String> siteNameMap =
                allSites.stream()
                        .collect(Collectors.toMap(Site::getId, Site::getName, (a, b) -> a));

        List<ClosingStockV2Response> result = new ArrayList<>(allKeys.size());
        for (SiteKey key : allKeys) {
            BigDecimal closingSL =
                    summaryQtyMap
                            .getOrDefault(key, BigDecimal.ZERO)
                            .add(gapQtyMap.getOrDefault(key, BigDecimal.ZERO))
                            .add(periodQtyMap.getOrDefault(key, BigDecimal.ZERO));
            BigDecimal avgCost =
                    avgCostMap
                            .getOrDefault(key.itemId(), Collections.emptyMap())
                            .getOrDefault(key.siteId(), BigDecimal.ZERO);
            BigDecimal closingGT = closingSL.multiply(avgCost);

            ItemInfo itemInfo = itemInfoMap.get(key.itemId());
            result.add(
                    ClosingStockV2Response.builder()
                            .itemCode(itemInfo != null ? itemInfo.getCode() : null)
                            .itemName(itemInfo != null ? itemInfo.getName() : null)
                            .unitName(itemInfo != null ? itemInfo.getUnitName() : null)
                            .itemGroup(itemInfo != null ? itemInfo.getGoodsGroupName() : null)
                            .itemType(itemInfo != null ? itemInfo.getGoodsTypeName() : null)
                            .siteCode(siteCodeMap.get(key.siteId()))
                            .siteName(siteNameMap.get(key.siteId()))
                            .slTonCuoi(closingSL)
                            .gtTonCuoi(closingGT)
                            .averageCost(avgCost)
                            .build());
        }

        result.sort(
                Comparator.comparing(
                                ClosingStockV2Response::getItemCode,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(
                                ClosingStockV2Response::getSiteCode,
                                Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    // /closing-stock-test — logic cũ: SL+GT từ item_warehouse_history
    // Đường history của /closing-stock-test: key hàng+site+kho, cộng checkpoint+gap+kỳ. Lượng và tiền đều lấy
    // net history; thiếu checkpoint bỏ gap, giá cuối=tiền/lượng, lượng 0 giá 0.
    @Transactional(readOnly = true)
    public List<ClosingStockV2Response> search(RequestContext ctx, ClosingStockV2Request request) {
        if (request == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.closing_stock_v2_report_request_required);
        if (request.getFromDate() == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.closing_stock_v2_report_from_date_required);
        if (request.getToDate() == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.closing_stock_v2_report_to_date_required);

        Long companyId = ctx.getCompanyId();
        Instant fromInstant = request.getFromDate();
        Instant toInstant = request.getToDate();

        List<Long> siteIds = resolveSiteIds(companyId, request);
        List<Long> itemIds = resolveItemIds(companyId, request);

        boolean hasSiteFilter = !siteIds.isEmpty();
        boolean hasItemFilter = !itemIds.isEmpty();
        if (!hasSiteFilter && !hasItemFilter) return Collections.emptyList();

        List<Long> warehouseIds = resolveWarehouseIds(companyId, request, siteIds);
        boolean warehouseIdsEmpty = warehouseIds.isEmpty();
        boolean itemIdsEmpty = !hasItemFilter;
        List<Long> safeWarehouseIds = warehouseIdsEmpty ? List.of(0L) : warehouseIds;
        List<Long> safeItemIds = itemIdsEmpty ? List.of(0L) : itemIds;

        LocalDate fromLocalDate = fromInstant.atZone(VN_ZONE).toLocalDate();
        LocalDate firstDayOfFromMonth = fromLocalDate.withDayOfMonth(1);
        LocalDate previousMonth = firstDayOfFromMonth.minusMonths(1);
        LocalDate lastClosedMonth =
                monthlySummaryRepo.findLatestClosedMonthBefore(companyId, firstDayOfFromMonth);
        if (lastClosedMonth != null && !lastClosedMonth.equals(previousMonth))
            lastClosedMonth = null;

        Map<Key, BigDecimal> summaryQtyMap = new HashMap<>();
        Map<Key, BigDecimal> summaryAmtMap = new HashMap<>();
        Instant gapStart;

        if (lastClosedMonth != null) {
            List<WarehouseMonthlySummary> summaryRows =
                    monthlySummaryRepo.findClosingByMonthWithFilters(
                            companyId,
                            lastClosedMonth,
                            safeWarehouseIds,
                            warehouseIdsEmpty,
                            safeItemIds,
                            itemIdsEmpty);
            for (WarehouseMonthlySummary s : summaryRows) {
                Key key = new Key(s.getItemId(), s.getSiteId(), s.getWarehouseId());
                summaryQtyMap.merge(
                        key,
                        s.getClosingQty() != null ? s.getClosingQty() : BigDecimal.ZERO,
                        BigDecimal::add);
                summaryAmtMap.merge(
                        key,
                        s.getClosingAmount() != null ? s.getClosingAmount() : BigDecimal.ZERO,
                        BigDecimal::add);
            }
            gapStart =
                    lastClosedMonth
                            .plusMonths(1)
                            .withDayOfMonth(1)
                            .atStartOfDay(VN_ZONE)
                            .toInstant();
        } else {
            gapStart = null;
        }

        Map<Key, BigDecimal> gapQtyMap = new HashMap<>();
        Map<Key, BigDecimal> gapAmtMap = new HashMap<>();
        if (gapStart != null && gapStart.isBefore(fromInstant)) {
            for (Object[] row :
                    historyRepo.findNetQtyInRange(
                            companyId,
                            gapStart,
                            fromInstant,
                            safeItemIds,
                            itemIdsEmpty,
                            safeWarehouseIds,
                            warehouseIdsEmpty)) {
                Key key =
                        new Key(
                                ((Number) row[0]).longValue(),
                                ((Number) row[1]).longValue(),
                                ((Number) row[2]).longValue());
                gapQtyMap.merge(
                        key,
                        row[3] != null ? (BigDecimal) row[3] : BigDecimal.ZERO,
                        BigDecimal::add);
            }
            for (Object[] row :
                    historyRepo.findNetAmountInRange(
                            companyId,
                            gapStart,
                            fromInstant,
                            safeItemIds,
                            itemIdsEmpty,
                            safeWarehouseIds,
                            warehouseIdsEmpty)) {
                Key key =
                        new Key(
                                ((Number) row[0]).longValue(),
                                ((Number) row[1]).longValue(),
                                ((Number) row[2]).longValue());
                gapAmtMap.merge(
                        key,
                        row[3] != null ? (BigDecimal) row[3] : BigDecimal.ZERO,
                        BigDecimal::add);
            }
        }

        Map<Key, BigDecimal> periodQtyMap =
                toNetQtyMap(
                        historyRepo.findNetQtyInRange(
                                companyId,
                                fromInstant,
                                toInstant,
                                safeItemIds,
                                itemIdsEmpty,
                                safeWarehouseIds,
                                warehouseIdsEmpty));

        Map<Key, BigDecimal> periodAmtMap = new HashMap<>();
        for (Object[] row :
                historyRepo.findNetAmountInRange(
                        companyId,
                        fromInstant,
                        toInstant,
                        safeItemIds,
                        itemIdsEmpty,
                        safeWarehouseIds,
                        warehouseIdsEmpty)) {
            Key key =
                    new Key(
                            ((Number) row[0]).longValue(),
                            ((Number) row[1]).longValue(),
                            ((Number) row[2]).longValue());
            periodAmtMap.merge(
                    key, row[3] != null ? (BigDecimal) row[3] : BigDecimal.ZERO, BigDecimal::add);
        }

        Set<Key> allKeys = new HashSet<>();
        allKeys.addAll(summaryQtyMap.keySet());
        allKeys.addAll(gapQtyMap.keySet());
        allKeys.addAll(periodQtyMap.keySet());
        if (allKeys.isEmpty()) return Collections.emptyList();

        Map<Long, ItemInfo> itemInfoMap = inventoryReportService.fetchItemInfoMap(companyId);
        Map<Long, String> siteNameMap = inventoryReportService.fetchSiteNameMap(companyId);
        Map<Long, String> warehouseNameMap =
                inventoryReportService.fetchWarehouseNameMap(companyId);
        Map<Long, String> siteCodeMap =
                siteRepo.findByCompanyId(companyId).stream()
                        .collect(Collectors.toMap(Site::getId, Site::getCode, (a, b) -> a));
        Map<Long, String> warehouseCodeMap =
                warehouseRepo.findByCompanyId(companyId).stream()
                        .collect(
                                Collectors.toMap(
                                        Warehouse::getId, Warehouse::getCode, (a, b) -> a));

        List<ClosingStockV2Response> result = new ArrayList<>(allKeys.size());
        for (Key key : allKeys) {
            BigDecimal closingSL =
                    summaryQtyMap
                            .getOrDefault(key, BigDecimal.ZERO)
                            .add(gapQtyMap.getOrDefault(key, BigDecimal.ZERO))
                            .add(periodQtyMap.getOrDefault(key, BigDecimal.ZERO));
            BigDecimal closingGT =
                    summaryAmtMap
                            .getOrDefault(key, BigDecimal.ZERO)
                            .add(gapAmtMap.getOrDefault(key, BigDecimal.ZERO))
                            .add(periodAmtMap.getOrDefault(key, BigDecimal.ZERO));
            BigDecimal avgCost =
                    closingSL.compareTo(BigDecimal.ZERO) != 0
                            ? closingGT.divide(closingSL, 6, java.math.RoundingMode.HALF_UP)
                            : BigDecimal.ZERO;

            ItemInfo itemInfo = itemInfoMap.get(key.itemId());
            result.add(
                    ClosingStockV2Response.builder()
                            .itemCode(itemInfo != null ? itemInfo.getCode() : null)
                            .itemName(itemInfo != null ? itemInfo.getName() : null)
                            .unitName(itemInfo != null ? itemInfo.getUnitName() : null)
                            .itemGroup(itemInfo != null ? itemInfo.getGoodsGroupName() : null)
                            .itemType(itemInfo != null ? itemInfo.getGoodsTypeName() : null)
                            .siteCode(siteCodeMap.get(key.siteId()))
                            .siteName(siteNameMap.get(key.siteId()))
                            .warehouseCode(warehouseCodeMap.get(key.warehouseId()))
                            .warehouseName(warehouseNameMap.get(key.warehouseId()))
                            .slTonCuoi(closingSL)
                            .gtTonCuoi(closingGT)
                            .averageCost(avgCost)
                            .build());
        }

        result.sort(
                Comparator.comparing(
                        ClosingStockV2Response::getItemCode,
                        Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    private Map<Key, BigDecimal> toNetQtyMap(List<Object[]> rows) {
        Map<Key, BigDecimal> map = new HashMap<>(rows.size());
        for (Object[] row : rows) {
            Key key =
                    new Key(
                            ((Number) row[0]).longValue(),
                            ((Number) row[1]).longValue(),
                            ((Number) row[2]).longValue());
            BigDecimal qty = row[3] != null ? (BigDecimal) row[3] : BigDecimal.ZERO;
            map.merge(key, qty, BigDecimal::add);
        }
        return map;
    }

    private List<Long> resolveSiteIds(Long companyId, ClosingStockV2Request request) {
        List<Long> ids = new ArrayList<>();
        if (request.getSiteIds() != null) ids.addAll(request.getSiteIds());
        if (request.getSiteCodes() != null && !request.getSiteCodes().isEmpty()) {
            siteRepo.findByCompanyId(companyId).stream()
                    .filter(s -> request.getSiteCodes().contains(s.getCode()))
                    .map(Site::getId)
                    .forEach(ids::add);
        }
        return ids.stream().distinct().collect(Collectors.toList());
    }

    private List<Long> resolveWarehouseIds(
            Long companyId, ClosingStockV2Request request, List<Long> siteIds) {
        List<Long> ids = new ArrayList<>();
        if (request.getWarehouseIds() != null) ids.addAll(request.getWarehouseIds());
        if (request.getWarehouseCodes() != null && !request.getWarehouseCodes().isEmpty()) {
            try (Stream<Warehouse> stream =
                    warehouseRepo.findByCompanyIdAndCodeIn(
                            companyId, new HashSet<>(request.getWarehouseCodes()))) {
                stream.map(Warehouse::getId).forEach(ids::add);
            }
        }
        ids = ids.stream().distinct().collect(Collectors.toList());
        if (ids.isEmpty() && !siteIds.isEmpty()) {
            try (Stream<Warehouse> stream =
                    warehouseRepo.findByCompanyIdAndSiteIdInAndStatus(companyId, siteIds, 1)) {
                stream.map(Warehouse::getId).forEach(ids::add);
            }
        }
        return ids;
    }

    private List<Long> resolveItemIds(Long companyId, ClosingStockV2Request request) {
        List<Long> ids = new ArrayList<>();
        if (request.getItemIds() != null) ids.addAll(request.getItemIds());
        if (request.getItemCodes() != null && !request.getItemCodes().isEmpty()) {
            itemRepo
                    .findByCompanyIdAndCodeIn(companyId, new HashSet<>(request.getItemCodes()))
                    .stream()
                    .map(Item::getId)
                    .forEach(ids::add);
        }
        return ids.stream().distinct().collect(Collectors.toList());
    }
}
