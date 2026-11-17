package com.xdp.inv.report.inventory_movement_site.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;

import com.xdp.inv.dto.request.ItemInfo;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.report.inventory_movement_site.dto.InventoryMovementSiteRequest;
import com.xdp.inv.report.inventory_movement_site.dto.InventoryMovementSiteResponse;
import com.xdp.inv.report.inventory_movement_site.dto.InventoryMovementSummaryRequest;
import com.xdp.inv.report.inventory_movement_site.dto.InventoryMovementSummaryResponse;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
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

// Theo site: checkpoint đúng tháng trước + gap + nhập/xuất kỳ; key hàng+site.
// Giao dịch thường từ inv_transaction; chuyển khác site từ lô SOURCE/TARGET, cùng site bỏ qua.
// Ví dụ từ ngày 05 đến trước ngày 10: checkpoint tháng trước=10, ngày 01-04 nhập ròng 2 (gap).
// Đầu ngày 05=10+2=12; trong [05,10) nhập 3, xuất 4: cuối=12+3-4=11; ngày 10 không thuộc kỳ.
// Chuyển 2 từ site A sang B: A xuất 2, B nhập 2; summary tăng cả nhập/xuất 2 nhưng tồn ròng không đổi.
// Thiếu checkpoint dùng nền 0; summary cộng theo itemCode, chuyển nội bộ có tác động ròng 0.
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryMovementSiteService {

    private final MdInventoryCatalog mdCatalog;

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final BigDecimal ZERO = BigDecimal.ZERO;

    private final WarehouseMonthlySummaryRepo monthlySummaryRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final LotTransactionRepo lotTransactionRepo;

    private final InventoryReportService inventoryReportService;

    record SiteKey(
            Long itemId,

            Long siteId
    ) {}

    // Lấy checkpoint đúng tháng trước, cộng gap để có tồn đầu rồi cộng nhập/xuất kỳ theo hàng+site.
    @Transactional(readOnly = true)
    public List<InventoryMovementSiteResponse> inventoryMovementSite(
            RequestContext ctx, InventoryMovementSiteRequest request) {
        // Validate đầu vào
        if (request == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .inventory_movement_site_report_request_required);
        if (request.getFromDate() == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .inventory_movement_site_report_from_date_required);
        if (request.getToDate() == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .inventory_movement_site_report_to_date_required);

        Long companyId = ctx.getCompanyId();
        Instant fromInstant = request.getFromDate();
        Instant toInstant = request.getToDate();

        // Bước 1: Resolve filter: siteCodes → siteIds, itemCodes → itemIds. Nếu cả 2 rỗng → return [] tránh
        // query toàn bộ
        List<SiteDTO> allSites = mdCatalog.allSites(RequestContext.of(companyId, "system"));

        List<Long> siteIds = new ArrayList<>();
        if (request.getSiteCodes() != null && !request.getSiteCodes().isEmpty()) {
            allSites.stream()
                    .filter(s -> request.getSiteCodes().contains(s.getCode()))
                    .map(SiteDTO::getId)
                    .forEach(siteIds::add);
        }

        List<Long> itemIds = new ArrayList<>();
        if (request.getItemCodes() != null && !request.getItemCodes().isEmpty()) {
            mdCatalog.itemsByCodes(RequestContext.of(companyId, "system"), new HashSet<>(request.getItemCodes())).values()
                    .stream()
                    .map(ItemDTO::getId)
                    .forEach(itemIds::add);
        }

        if (siteIds.isEmpty() && itemIds.isEmpty()) return Collections.emptyList();

        boolean siteIdsEmpty = siteIds.isEmpty();
        boolean itemIdsEmpty = itemIds.isEmpty();
        List<Long> safeSiteIds = siteIdsEmpty ? List.of(0L) : siteIds;
        List<Long> safeItemIds = itemIdsEmpty ? List.of(0L) : itemIds;

        // Bước 2: Chỉ lấy đúng tháng liền trước fromDate. Tháng xa hơn → opening = 0, không scan toàn bộ
        // history
        LocalDate fromLocalDate = fromInstant.atZone(VN_ZONE).toLocalDate();
        LocalDate firstDayOfFromMonth = fromLocalDate.withDayOfMonth(1);
        LocalDate previousMonth = firstDayOfFromMonth.minusMonths(1);
        LocalDate lastClosedMonth =
                monthlySummaryRepo.findLatestClosedMonthBefore(companyId, firstDayOfFromMonth);
        if (lastClosedMonth != null && !lastClosedMonth.equals(previousMonth)) {
            lastClosedMonth = null;
        }

        // Bước 3: Opening base: closingQty + closingAmount từ summary. gapStart luôn = đầu tháng fromDate
        Instant gapStart = firstDayOfFromMonth.atStartOfDay(VN_ZONE).toInstant();

        Map<SiteKey, BigDecimal> summaryQtyMap = new HashMap<>();
        Map<SiteKey, BigDecimal> summaryAmtMap = new HashMap<>();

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
                        key, s.getClosingQty() != null ? s.getClosingQty() : ZERO, BigDecimal::add);
                summaryAmtMap.merge(
                        key,
                        s.getClosingAmount() != null ? s.getClosingAmount() : ZERO,
                        BigDecimal::add);
            }
        }

        // Bước 4+5+6: Gap [gapStart, fromDate) và Period [fromDate, toDate) gộp vào 2 query. Nguồn giao dịch
        // thường lấy inv_transaction; dòng phải tồn tại và thỏa query theo tenant/kỳ/loại. Điều chỉnh được
        // tính khi có inv_transaction phù hợp với query; không suy ra nguồn DIRECT/AUDIT chỉ từ loại giao
        // dịch. không có inv_transaction → những phiếu này sẽ không xuất hiện trong slNhap/slXuat.
        // SPLIT/MERGE tự nhiên bị loại (không tạo inv_transaction) → không phồng slNhap/slXuat. TRANSFER cùng
        // site: bỏ qua (net SL/GT = 0, hàng không rời site). TRANSFER khác site: xử lý riêng qua
        // lot_transaction SOURCE/TARGET.
        Map<SiteKey, BigDecimal> gapQtyMap = new HashMap<>();
        Map<SiteKey, BigDecimal> gapAmtMap = new HashMap<>();
        Map<SiteKey, BigDecimal> inboundSLMap = new HashMap<>();
        Map<SiteKey, BigDecimal> outboundSLMap = new HashMap<>();
        Map<SiteKey, BigDecimal> inboundGTMap = new HashMap<>();
        Map<SiteKey, BigDecimal> outboundGTMap = new HashMap<>();

        // Query 1: inv_transaction — gap + period trong 1 roundtrip row: [item_id, site_id, gap_net_qty,
        // gap_net_amt, period_inbound_qty, period_inbound_amt, period_outbound_qty, period_outbound_amt]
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
            if (gapStart.isBefore(fromInstant)) {
                gapQtyMap.merge(key, row[2] != null ? (BigDecimal) row[2] : ZERO, BigDecimal::add);
                gapAmtMap.merge(key, row[3] != null ? (BigDecimal) row[3] : ZERO, BigDecimal::add);
            }
            inboundSLMap.merge(key, row[4] != null ? (BigDecimal) row[4] : ZERO, BigDecimal::add);
            inboundGTMap.merge(key, row[5] != null ? (BigDecimal) row[5] : ZERO, BigDecimal::add);
            outboundSLMap.merge(key, row[6] != null ? (BigDecimal) row[6] : ZERO, BigDecimal::add);
            outboundGTMap.merge(key, row[7] != null ? (BigDecimal) row[7] : ZERO, BigDecimal::add);
        }

        // Query 2: TRANSFER khác site — gap + period + header detection trong 1 roundtrip (CTE) row:
        // [item_id, site_id, gap_in_qty, gap_in_amt, gap_out_qty, gap_out_amt, period_in_qty, period_in_amt,
        // period_out_qty, period_out_amt]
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
            if (gapStart.isBefore(fromInstant)) {
                BigDecimal gapNetQty =
                        (row[2] != null ? (BigDecimal) row[2] : ZERO)
                                .subtract(row[4] != null ? (BigDecimal) row[4] : ZERO);
                BigDecimal gapNetAmt =
                        (row[3] != null ? (BigDecimal) row[3] : ZERO)
                                .subtract(row[5] != null ? (BigDecimal) row[5] : ZERO);
                gapQtyMap.merge(key, gapNetQty, BigDecimal::add);
                gapAmtMap.merge(key, gapNetAmt, BigDecimal::add);
            }
            inboundSLMap.merge(key, row[6] != null ? (BigDecimal) row[6] : ZERO, BigDecimal::add);
            inboundGTMap.merge(key, row[7] != null ? (BigDecimal) row[7] : ZERO, BigDecimal::add);
            outboundSLMap.merge(key, row[8] != null ? (BigDecimal) row[8] : ZERO, BigDecimal::add);
            outboundGTMap.merge(key, row[9] != null ? (BigDecimal) row[9] : ZERO, BigDecimal::add);
        }

        // Bước 7: Build allKeys trước, rồi load item info chỉ cho itemId có trong kết quả
        Set<SiteKey> allKeys = new HashSet<>();
        allKeys.addAll(summaryQtyMap.keySet());
        allKeys.addAll(gapQtyMap.keySet());
        allKeys.addAll(inboundSLMap.keySet());
        allKeys.addAll(outboundSLMap.keySet());

        if (allKeys.isEmpty()) return Collections.emptyList();

        // Set<Long> neededItemIds = allKeys.stream().map(SiteKey::itemId).collect(Collectors.toSet());
        Map<Long, ItemInfo> itemInfoMap = inventoryReportService.fetchItemInfoMap(companyId);
        Map<Long, String> siteNameMap = inventoryReportService.fetchSiteNameMap(companyId);
        Map<Long, String> siteCodeMap =
                allSites.stream()
                        .collect(Collectors.toMap(SiteDTO::getId, SiteDTO::getCode, (a, b) -> a));

        // Bước 8: Build result: openingSL/GT = summary + gap; closingSL/GT = opening + period
        List<InventoryMovementSiteResponse> result = new ArrayList<>(allKeys.size());
        for (SiteKey key : allKeys) {
            BigDecimal openingSL =
                    summaryQtyMap.getOrDefault(key, ZERO).add(gapQtyMap.getOrDefault(key, ZERO));
            BigDecimal openingGT =
                    summaryAmtMap.getOrDefault(key, ZERO).add(gapAmtMap.getOrDefault(key, ZERO));
            BigDecimal slNhap = inboundSLMap.getOrDefault(key, ZERO);
            BigDecimal slXuat = outboundSLMap.getOrDefault(key, ZERO);
            BigDecimal gtNhap = inboundGTMap.getOrDefault(key, ZERO);
            BigDecimal gtXuat = outboundGTMap.getOrDefault(key, ZERO);

            ItemInfo itemInfo = itemInfoMap.get(key.itemId());
            result.add(
                    InventoryMovementSiteResponse.builder()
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
                            .slTonCuoi(openingSL.add(slNhap).subtract(slXuat))
                            .gtTonCuoi(openingGT.add(gtNhap).subtract(gtXuat))
                            .build());
        }

        result.sort(
                Comparator.comparing(
                        InventoryMovementSiteResponse::getItemCode,
                        Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    // Gộp tất cả site → gọi inventoryMovementSite() với toàn bộ siteCodes rồi aggregate theo itemCode
    // Cộng kết quả các site về itemCode; tổng nhập/xuất giữ cả hai phía chuyển nội bộ, chỉ tác động ròng
    // chuyển nội bộ bằng 0.
    public List<InventoryMovementSummaryResponse> summarize(
            RequestContext ctx, InventoryMovementSummaryRequest request) {
        if (request == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .inventory_movement_summary_report_request_required);
        if (request.getFromDate() == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .inventory_movement_summary_report_from_date_required);
        if (request.getToDate() == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode
                            .inventory_movement_summary_report_to_date_required);

        Long companyId = ctx.getCompanyId();

        List<String> allSiteCodes =
                mdCatalog.allSites(RequestContext.of(companyId, "system")).stream()
                        .map(SiteDTO::getCode)
                        .collect(Collectors.toList());

        InventoryMovementSiteRequest internalRequest = new InventoryMovementSiteRequest();
        internalRequest.setFromDate(request.getFromDate());
        internalRequest.setToDate(request.getToDate());
        internalRequest.setSiteCodes(allSiteCodes);
        internalRequest.setItemCodes(request.getItemCodes());

        List<InventoryMovementSiteResponse> siteRows = inventoryMovementSite(ctx, internalRequest);

        Map<String, InventoryMovementSummaryResponse> grouped = new LinkedHashMap<>();
        for (InventoryMovementSiteResponse row : siteRows) {
            String itemCode = row.getItemCode() != null ? row.getItemCode() : "";
            InventoryMovementSummaryResponse summary =
                    grouped.computeIfAbsent(
                            itemCode,
                            k ->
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
                                            .build());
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
}
