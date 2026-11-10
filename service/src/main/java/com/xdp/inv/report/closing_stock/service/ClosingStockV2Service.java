package com.xdp.inv.report.closing_stock.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;

import com.xdp.inv.dto.request.ItemInfo;
import com.xdp.inv.model.*;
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

    private final MdInventoryCatalog mdCatalog;

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private final WarehouseMonthlySummaryRepo monthlySummaryRepo;
    private final ItemWarehouseHistoryRepo historyRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final LotTransactionRepo lotTransactionRepo;
    private final PricingPeriodBalanceRepo pricingPeriodBalanceRepo;


    private final InventoryReportService inventoryReportService;

    record Key(Long itemId,

               Long siteId,

               Long warehouseId) {
    }

    record SiteKey(Long itemId,

                   Long siteId) {
    }

    // Theo yều BA báo lấy từ bảng giao dịch thay vì các bảng ngầm history
    // Đường /closing-stock: tính lượng theo hàng+site từ checkpoint+gap+kỳ; chuyển khác site cộng riêng. Tiền
    // cuối=lượng cuối×giá PricingPeriodBalance SITE của tháng toDate; thiếu giá dùng 0, không lọc kho.
    // /closing-stock: SL từ inv_transaction + lot_transaction theo (itemId, siteId, warehouseId), avgCost từ PricingPeriodBalance
    @Transactional(readOnly = true)
    public List<ClosingStockV2Response> searchByInvTx(RequestContext ctx, ClosingStockV2Request request) {
        if (request == null)
            throw new BusinessException(ApplicationConstants.ValidationCode.closing_stock_v2_report_request_required);
        if (request.getFromDate() == null)
            throw new BusinessException(ApplicationConstants.ValidationCode.closing_stock_v2_report_from_date_required);
        if (request.getToDate() == null)
            throw new BusinessException(ApplicationConstants.ValidationCode.closing_stock_v2_report_to_date_required);

        Long companyId = ctx.getCompanyId();
        Instant fromInstant = request.getFromDate();
        Instant toInstant = request.getToDate();

        List<SiteDTO> allSites = mdCatalog.allSites(RequestContext.of(companyId, "system"));

        List<Long> siteIds = new ArrayList<>();
        if (request.getSiteIds() != null) siteIds.addAll(request.getSiteIds());
        if (request.getSiteCodes() != null && !request.getSiteCodes().isEmpty()) {
            allSites.stream().filter(s -> request.getSiteCodes().contains(s.getCode())).map(SiteDTO::getId).forEach(siteIds::add);
        }
        siteIds = siteIds.stream().distinct().collect(Collectors.toList());

        List<Long> warehouseIds = resolveWarehouseIds(companyId, request, siteIds);
        boolean hasWarehouseFilter = (request.getWarehouseIds() != null && !request.getWarehouseIds().isEmpty()) || (request.getWarehouseCodes() != null && !request.getWarehouseCodes().isEmpty());

        if (siteIds.isEmpty() && hasWarehouseFilter && !warehouseIds.isEmpty()) {
            mdCatalog.warehousesByIds(RequestContext.of(companyId, "system"), new HashSet<>(warehouseIds)).values().stream().map(WarehouseDTO::getSiteId).filter(Objects::nonNull).distinct().forEach(siteIds::add);
        }

        List<Long> itemIds = resolveItemIds(companyId, request);

        boolean siteIdsEmpty = siteIds.isEmpty();
        boolean itemIdsEmpty = itemIds.isEmpty();
        boolean warehouseIdsEmpty = warehouseIds.isEmpty();
        if (siteIdsEmpty && itemIdsEmpty && !hasWarehouseFilter) return Collections.emptyList();

        List<Long> safeSiteIds = siteIdsEmpty ? List.of(0L) : siteIds;
        List<Long> safeWarehouseIds = warehouseIdsEmpty ? List.of(0L) : warehouseIds;
        List<Long> safeItemIds = itemIdsEmpty ? List.of(0L) : itemIds;

        // Tháng chốt liền trước fromDate
        LocalDate fromLocalDate = fromInstant.atZone(VN_ZONE).toLocalDate();
        LocalDate firstDayOfFromMonth = fromLocalDate.withDayOfMonth(1);
        LocalDate previousMonth = firstDayOfFromMonth.minusMonths(1);
        LocalDate lastClosedMonth = monthlySummaryRepo.findLatestClosedMonthBefore(companyId, firstDayOfFromMonth);
        if (lastClosedMonth != null && !lastClosedMonth.equals(previousMonth)) lastClosedMonth = null;

        // Opening SL từ warehouse_monthly_summary theo (itemId, siteId, warehouseId)
        Map<Key, BigDecimal> summaryQtyMap = new HashMap<>();
        Instant gapStart = firstDayOfFromMonth.atStartOfDay(VN_ZONE).toInstant();

        if (lastClosedMonth != null) {
            List<WarehouseMonthlySummary> summaryRows = monthlySummaryRepo.findClosingByMonthWithFilters(companyId, lastClosedMonth, safeWarehouseIds, warehouseIdsEmpty, safeItemIds, itemIdsEmpty);
            for (WarehouseMonthlySummary s : summaryRows) {
                if (!siteIdsEmpty && !siteIds.contains(s.getSiteId())) continue;
                Key key = new Key(s.getItemId(), s.getSiteId(), s.getWarehouseId());
                summaryQtyMap.merge(key, s.getClosingQty() != null ? s.getClosingQty() : BigDecimal.ZERO, BigDecimal::add);
            }
        }

        // Gap + Period SL từ inv_transaction và lot_transaction (1 query mỗi loại)
        // Gap + Period SL từ inv_transaction và lot_transaction (chi tiết theo warehouseId)
        Map<Key, BigDecimal> gapQtyMap = new HashMap<>();
        Map<Key, BigDecimal> periodQtyMap = new HashMap<>();

        for (Object[] row : invTransactionRepo.findGapAndPeriodByWarehouseInRange(companyId, gapStart, fromInstant, toInstant, safeItemIds, itemIdsEmpty, safeSiteIds, siteIdsEmpty, safeWarehouseIds, warehouseIdsEmpty, TransactionType.INBOUND_TYPES, TransactionType.OUTBOUND_TYPES, TransactionType.TRANSFER_TYPES)) {
            Key key = new Key(toLong(row[0]), toLong(row[1]), toLong(row[2]));
            BigDecimal gapNet = row[3] != null ? (BigDecimal) row[3] : BigDecimal.ZERO;
            BigDecimal periodIn = row[5] != null ? (BigDecimal) row[5] : BigDecimal.ZERO;
            BigDecimal periodOut = row[7] != null ? (BigDecimal) row[7] : BigDecimal.ZERO;
            gapQtyMap.merge(key, gapNet, BigDecimal::add);
            periodQtyMap.merge(key, periodIn.subtract(periodOut), BigDecimal::add);
        }

        for (Object[] row : lotTransactionRepo.findTransferWarehouseGapAndPeriod(companyId, gapStart, fromInstant, toInstant, safeItemIds, itemIdsEmpty, safeSiteIds, siteIdsEmpty, safeWarehouseIds, warehouseIdsEmpty, TransactionType.TRANSFER_TYPES)) {
            Key key = new Key(toLong(row[0]), toLong(row[1]), toLong(row[2]));
            BigDecimal gapNet = (row[3] != null ? (BigDecimal) row[3] : BigDecimal.ZERO).subtract(row[5] != null ? (BigDecimal) row[5] : BigDecimal.ZERO);
            BigDecimal periodNet = (row[7] != null ? (BigDecimal) row[7] : BigDecimal.ZERO).subtract(row[9] != null ? (BigDecimal) row[9] : BigDecimal.ZERO);
            gapQtyMap.merge(key, gapNet, BigDecimal::add);
            periodQtyMap.merge(key, periodNet, BigDecimal::add);
        }

        Set<Key> allKeys = new HashSet<>();
        allKeys.addAll(summaryQtyMap.keySet());
        allKeys.addAll(gapQtyMap.keySet());
        allKeys.addAll(periodQtyMap.keySet());
        if (allKeys.isEmpty()) return Collections.emptyList();

        // avgCost từ PricingPeriodBalance level=WAREHOUSE hoặc level=SITE tháng toDate
        String toPeriod = toInstant.atZone(VN_ZONE).format(DateTimeFormatter.ofPattern("yyyy-MM"));
        Map<Key, BigDecimal> whAvgCostMap = new HashMap<>();
        for (PricingPeriodBalance pb : pricingPeriodBalanceRepo.findByPeriodAndCompanyIdAndLevel(toPeriod, companyId, "WAREHOUSE")) {
            if (pb.getAverageCost() != null) {
                whAvgCostMap.put(new Key(pb.getItemId(), pb.getSiteId(), pb.getWarehouseId()), pb.getAverageCost());
            }
        }
        Map<SiteKey, BigDecimal> siteAvgCostMap = new HashMap<>();
        for (PricingPeriodBalance pb : pricingPeriodBalanceRepo.findByPeriodAndCompanyIdAndLevel(toPeriod, companyId, "SITE")) {
            if (pb.getAverageCost() != null) {
                siteAvgCostMap.put(new SiteKey(pb.getItemId(), pb.getSiteId()), pb.getAverageCost());
            }
        }

        Map<Long, ItemInfo> itemInfoMap = inventoryReportService.fetchItemInfoMap(companyId);
        Map<Long, String> siteCodeMap = allSites.stream().collect(Collectors.toMap(SiteDTO::getId, SiteDTO::getCode, (a, b) -> a));
        Map<Long, String> siteNameMap = allSites.stream().collect(Collectors.toMap(SiteDTO::getId, SiteDTO::getName, (a, b) -> a));
        Map<Long, String> warehouseCodeMap = mdCatalog.allWarehouses(RequestContext.of(companyId, "system")).stream().collect(Collectors.toMap(WarehouseDTO::getId, WarehouseDTO::getCode, (a, b) -> a));
        Map<Long, String> warehouseNameMap = inventoryReportService.fetchWarehouseNameMap(companyId);

        List<ClosingStockV2Response> result = new ArrayList<>(allKeys.size());
        for (Key key : allKeys) {
            BigDecimal closingSL = summaryQtyMap.getOrDefault(key, BigDecimal.ZERO).add(gapQtyMap.getOrDefault(key, BigDecimal.ZERO)).add(periodQtyMap.getOrDefault(key, BigDecimal.ZERO));
            BigDecimal avgCost = whAvgCostMap.get(key);
            if (avgCost == null) {
                avgCost = siteAvgCostMap.getOrDefault(new SiteKey(key.itemId(), key.siteId()), BigDecimal.ZERO);
            }
            BigDecimal closingGT = closingSL.multiply(avgCost);

            ItemInfo itemInfo = itemInfoMap.get(key.itemId());
            result.add(ClosingStockV2Response.builder().itemCode(itemInfo != null ? itemInfo.getCode() : null).itemName(itemInfo != null ? itemInfo.getName() : null).unitName(itemInfo != null ? itemInfo.getUnitName() : null).itemGroup(itemInfo != null ? itemInfo.getGoodsGroupName() : null).itemType(itemInfo != null ? itemInfo.getGoodsTypeName() : null).siteCode(siteCodeMap.get(key.siteId())).siteName(siteNameMap.get(key.siteId())).warehouseCode(warehouseCodeMap.get(key.warehouseId())).warehouseName(warehouseNameMap.get(key.warehouseId())).slTonCuoi(closingSL).gtTonCuoi(closingGT).averageCost(avgCost).build());
        }

        result.sort(Comparator.comparing(ClosingStockV2Response::getItemCode, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(ClosingStockV2Response::getSiteCode, Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(ClosingStockV2Response::getWarehouseCode, Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    private List<Long> resolveWarehouseIds(Long companyId, ClosingStockV2Request request, List<Long> siteIds) {
        List<Long> ids = new ArrayList<>();
        if (request.getWarehouseIds() != null) ids.addAll(request.getWarehouseIds());
        if (request.getWarehouseCodes() != null && !request.getWarehouseCodes().isEmpty()) {
            try (Stream<WarehouseDTO> stream = mdCatalog.warehousesByCodes(RequestContext.of(companyId, "system"), new HashSet<>(request.getWarehouseCodes())).values().stream()) {
                stream.map(WarehouseDTO::getId).forEach(ids::add);
            }
        }
        ids = ids.stream().distinct().collect(Collectors.toList());
        if (ids.isEmpty() && !siteIds.isEmpty()) {
            try (Stream<WarehouseDTO> stream = mdCatalog.allWarehouses(RequestContext.of(companyId, "system")).stream().filter(warehouse -> siteIds.contains(warehouse.getSiteId()) && Integer.valueOf(1).equals(warehouse.getStatus()))) {
                stream.map(WarehouseDTO::getId).forEach(ids::add);
            }
        }
        return ids;
    }

    private List<Long> resolveItemIds(Long companyId, ClosingStockV2Request request) {
        List<Long> ids = new ArrayList<>();
        if (request.getItemIds() != null) ids.addAll(request.getItemIds());
        if (request.getItemCodes() != null && !request.getItemCodes().isEmpty()) {
            mdCatalog.itemsByCodes(RequestContext.of(companyId, "system"), new HashSet<>(request.getItemCodes())).values().stream().map(ItemDTO::getId).forEach(ids::add);
        }
        return ids.stream().distinct().collect(Collectors.toList());
    }

    private static Long toLong(Object value) {
        return value != null ? ((Number) value).longValue() : null;
    }
}
