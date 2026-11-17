package com.xdp.inv.report.stock_card.service;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.xdp.md.sdk.dto.CategoryDetailsDTO;

import com.xdp.inv.dto.request.ItemInfo;
import com.xdp.inv.model.WarehouseMonthlySummary;
import com.xdp.inv.report.stock_card.dto.StockCardRequest;
import com.xdp.inv.report.stock_card.dto.StockCardResponse;
import com.xdp.inv.report.stock_card.dto.StockCardRow;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.LotTransactionRepo;
import com.xdp.inv.repository.WarehouseMonthlySummaryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.*;
import java.util.stream.Collectors;

// Thẻ kho hiện theo hàng+site: đầu=checkpoint+gap; chạy lượng/tiền theo thời gian giao dịch.
// Ví dụ đầu kỳ 10 cái/100 tiền; dòng 1 nhập 3 cái/45 tiền, dòng 2 xuất 2 cái/20 tiền.
// Sau dòng 1: lượng=13, tiền=145; sau dòng 2: lượng=11, tiền=125; tiền cộng/trừ theo nguồn giao dịch.
// Chạy theo thứ tự thời gian trên hàng+site; không lấy 125/11 để định giá lại tiền xuất của dòng 2.
// Chuyển cùng site loại; thiếu checkpoint nền 0; cùng timestamp chưa có khóa ID phụ.
@Slf4j
@Service
@RequiredArgsConstructor
public class StockCardService {

    private final MdInventoryCatalog mdCatalog;

    private static final ZoneId VN_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static final String OPENING = "OPENING";

    private final WarehouseMonthlySummaryRepo monthlySummaryRepo;
    private final InvTransactionRepo invTransactionRepo;
    private final LotTransactionRepo lotTransactionRepo;


    record SiteKey(
            Long itemId,

            Long siteId
    ) {}

    // Dựng đầu kỳ từ checkpoint+gap, ghép giao dịch thường và chuyển khác site. Sắp theo thời gian rồi chạy
    // số dư trên từng hàng+site; tiền lấy nguồn lưu, không tính WAC.
    @Transactional(readOnly = true)
    public List<StockCardResponse> search(RequestContext ctx, StockCardRequest request) {
        if (request == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.stock_card_report_request_required);
        if (request.getFromDate() == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.stock_card_report_from_date_required);
        if (request.getToDate() == null)
            throw new BusinessException(
                    ApplicationConstants.ValidationCode.stock_card_report_to_date_required);

        Long companyId = ctx.getCompanyId();
        Instant fromInstant = request.getFromDate();
        Instant toInstant = request.getToDate();

        // Resolve filter — itemCodes bắt buộc; siteCodes rỗng → siteIdsEmpty=true → query không filter site
        List<SiteDTO> allSites = mdCatalog.allSites(RequestContext.of(companyId, "system"));

        List<Long> siteIds = new ArrayList<>();
        if (request.getSiteCodes() != null && !request.getSiteCodes().isEmpty()) {
            allSites.stream()
                    .filter(s -> request.getSiteCodes().contains(s.getCode()))
                    .map(SiteDTO::getId)
                    .forEach(siteIds::add);
        }

        List<ItemDTO> neededItems =
                mdCatalog.itemsByCodes(RequestContext.of(companyId, "system"), new HashSet<>(request.getItemCodes())).values().stream().toList();
        if (neededItems.isEmpty()) return Collections.emptyList();

        List<Long> itemIds = neededItems.stream().map(ItemDTO::getId).collect(Collectors.toList());

        Map<Long, ItemInfo> itemInfoMap =
                neededItems.stream()
                        .collect(
                                Collectors.toMap(
                                        ItemDTO::getId,
                                        item ->
                                                new ItemInfo(
                                                        item.getCode(),
                                                        item.getName(),
                                                        item.getUnit() != null
                                                                ? item.getUnit()
                                                                : "",
                                                        null,
                                                        null,
                                                        item.getPricingMethod())));

        boolean siteIdsEmpty = siteIds.isEmpty();
        List<Long> safeSiteIds = siteIdsEmpty ? List.of(0L) : siteIds;

        // Tìm tháng chốt liền trước fromDate
        LocalDate fromLocalDate = fromInstant.atZone(VN_ZONE).toLocalDate();
        LocalDate firstDayOfFromMonth = fromLocalDate.withDayOfMonth(1);
        LocalDate previousMonth = firstDayOfFromMonth.minusMonths(1);
        LocalDate lastClosedMonth =
                monthlySummaryRepo.findLatestClosedMonthBefore(companyId, firstDayOfFromMonth);
        if (lastClosedMonth != null && !lastClosedMonth.equals(previousMonth))
            lastClosedMonth = null;

        // Bước 3: Opening base từ warehouse_monthly_summary
        Map<SiteKey, BigDecimal> summaryQtyMap = new HashMap<>();
        Map<SiteKey, BigDecimal> summaryAmtMap = new HashMap<>();
        Instant gapStart = firstDayOfFromMonth.atStartOfDay(VN_ZONE).toInstant();

        if (lastClosedMonth != null) {
            List<WarehouseMonthlySummary> summaryRows =
                    monthlySummaryRepo.findClosingByMonthWithFilters(
                            companyId, lastClosedMonth, List.of(0L), true, itemIds, false);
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

        // Bước 4: Gap [gapStart, fromDate) — inv_transaction net + TRANSFER lot_transaction net
        Map<SiteKey, BigDecimal> gapQtyMap = new HashMap<>();
        Map<SiteKey, BigDecimal> gapAmtMap = new HashMap<>();

        if (gapStart.isBefore(fromInstant)) {
            // non-TRANSFER gap từ inv_transaction
            for (Object[] row :
                    invTransactionRepo.findGapAndPeriodBySiteInRange(
                            companyId,
                            gapStart,
                            fromInstant,
                            fromInstant,
                            itemIds,
                            false,
                            safeSiteIds,
                            siteIdsEmpty,
                            TransactionType.INBOUND_TYPES,
                            TransactionType.OUTBOUND_TYPES,
                            TransactionType.TRANSFER_TYPES)) {
                SiteKey key =
                        new SiteKey(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
                gapQtyMap.merge(key, row[2] != null ? (BigDecimal) row[2] : ZERO, BigDecimal::add);
                gapAmtMap.merge(key, row[3] != null ? (BigDecimal) row[3] : ZERO, BigDecimal::add);
            }
            // TRANSFER khác site gap từ lot_transaction
            for (Object[] row :
                    lotTransactionRepo.findTransferDiffSiteGapAndPeriod(
                            companyId,
                            gapStart,
                            fromInstant,
                            fromInstant,
                            itemIds,
                            false,
                            safeSiteIds,
                            siteIdsEmpty,
                            TransactionType.TRANSFER_TYPES)) {
                SiteKey key =
                        new SiteKey(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
                BigDecimal netQty =
                        (row[2] != null ? (BigDecimal) row[2] : ZERO)
                                .subtract(row[4] != null ? (BigDecimal) row[4] : ZERO);
                BigDecimal netAmt =
                        (row[3] != null ? (BigDecimal) row[3] : ZERO)
                                .subtract(row[5] != null ? (BigDecimal) row[5] : ZERO);
                gapQtyMap.merge(key, netQty, BigDecimal::add);
                gapAmtMap.merge(key, netAmt, BigDecimal::add);
            }
        }

        // Bước 5: Period detail rows [fromDate, toDate) — từng dòng giao dịch theo thứ tự thời gian
        // non-TRANSFER: inv_transaction rows
        List<Object[]> txRows =
                new ArrayList<>(
                        invTransactionRepo.findDetailRowsByItemSiteInRange(
                                companyId,
                                fromInstant,
                                toInstant,
                                itemIds,
                                safeSiteIds,
                                siteIdsEmpty,
                                TransactionType.INBOUND_TYPES,
                                TransactionType.OUTBOUND_TYPES,
                                TransactionType.TRANSFER_TYPES));

        // TRANSFER khác site: lot_transaction rows
        txRows.addAll(
                lotTransactionRepo.findTransferDiffSiteDetailRows(
                        companyId,
                        fromInstant,
                        toInstant,
                        itemIds,
                        safeSiteIds,
                        siteIdsEmpty,
                        TransactionType.TRANSFER_TYPES));

        // Merge và sort theo (item_id, site_id, trans_date)
        txRows.sort(
                Comparator.comparingLong((Object[] r) -> ((Number) r[0]).longValue())
                        .thenComparingLong(r -> ((Number) r[1]).longValue())
                        .thenComparing(r -> toInstant(r[9])));

        Map<SiteKey, List<Object[]>> txByKey = new LinkedHashMap<>();
        for (Object[] row : txRows) {
            SiteKey key = new SiteKey(((Number) row[0]).longValue(), ((Number) row[1]).longValue());
            txByKey.computeIfAbsent(key, k -> new ArrayList<>()).add(row);
        }
        for (SiteKey key : summaryQtyMap.keySet())
            txByKey.putIfAbsent(key, Collections.emptyList());
        for (SiteKey key : gapQtyMap.keySet()) txByKey.putIfAbsent(key, Collections.emptyList());

        Map<Long, String> siteCodeMap =
                allSites.stream()
                        .collect(Collectors.toMap(SiteDTO::getId, SiteDTO::getCode, (a, b) -> a));
        Map<Long, String> siteNameMap =
                allSites.stream()
                        .collect(Collectors.toMap(SiteDTO::getId, SiteDTO::getName, (a, b) -> a));

        List<StockCardResponse> result = new ArrayList<>();

        for (Map.Entry<SiteKey, List<Object[]>> entry : txByKey.entrySet()) {
            SiteKey key = entry.getKey();
            List<Object[]> transactions = entry.getValue();

            BigDecimal openingSL =
                    summaryQtyMap.getOrDefault(key, ZERO).add(gapQtyMap.getOrDefault(key, ZERO));
            BigDecimal openingGT =
                    summaryAmtMap.getOrDefault(key, ZERO).add(gapAmtMap.getOrDefault(key, ZERO));
            ItemInfo itemInfo = itemInfoMap.get(key.itemId());

            BigDecimal slPsNhap = ZERO, gtPsNhap = ZERO;
            BigDecimal slPsXuat = ZERO, gtPsXuat = ZERO;
            BigDecimal runningQty = openingSL;
            BigDecimal runningAmount = openingGT;

            List<StockCardRow> rows = new ArrayList<>();
            rows.add(
                    StockCardRow.builder()
                            .transactionType(OPENING)
                            .runningQty(openingSL)
                            .runningAmount(openingGT)
                            .build());

            for (Object[] tx : transactions) {
                // [item_id(0), site_id(1), action(2), command(3), qty(4), amount(5), header_id(6),
                // header_code(7), description(8), trans_date(9)]
                String command = (String) tx[3];
                BigDecimal qty = tx[4] != null ? (BigDecimal) tx[4] : ZERO;
                BigDecimal amount = tx[5] != null ? (BigDecimal) tx[5] : ZERO;
                boolean isIncrease = "INCREASE".equals(command);

                if (isIncrease) {
                    runningQty = runningQty.add(qty);
                    runningAmount = runningAmount.add(amount);
                    slPsNhap = slPsNhap.add(qty);
                    gtPsNhap = gtPsNhap.add(amount);
                } else {
                    runningQty = runningQty.subtract(qty);
                    runningAmount = runningAmount.subtract(amount);
                    slPsXuat = slPsXuat.add(qty);
                    gtPsXuat = gtPsXuat.add(amount);
                }

                rows.add(
                        StockCardRow.builder()
                                .transDate(toInstant(tx[9]))
                                .invHeaderCode((String) tx[7])
                                .description((String) tx[8])
                                .transactionType((String) tx[2])
                                .inboundQty(isIncrease ? qty : null)
                                .inboundAmount(isIncrease ? amount : null)
                                .outboundQty(isIncrease ? null : qty)
                                .outboundAmount(isIncrease ? null : amount)
                                .runningQty(runningQty)
                                .runningAmount(runningAmount)
                                .build());
            }

            result.add(
                    StockCardResponse.builder()
                            .itemCode(itemInfo != null ? itemInfo.getCode() : null)
                            .itemName(itemInfo != null ? itemInfo.getName() : null)
                            .unitName(itemInfo != null ? itemInfo.getUnitName() : null)
                            .itemGroup(itemInfo != null ? itemInfo.getGoodsGroupName() : null)
                            .itemType(itemInfo != null ? itemInfo.getGoodsTypeName() : null)
                            .siteCode(siteCodeMap.get(key.siteId()))
                            .siteName(siteNameMap.get(key.siteId()))
                            .slTonDau(openingSL)
                            .gtTonDau(openingGT)
                            .slPsNhap(slPsNhap)
                            .gtPsNhap(gtPsNhap)
                            .slPsXuat(slPsXuat)
                            .gtPsXuat(gtPsXuat)
                            .slTonCuoi(runningQty)
                            .gtTonCuoi(runningAmount)
                            .rows(rows)
                            .build());
        }

        result.sort(
                Comparator.comparing(
                                StockCardResponse::getItemCode,
                                Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(
                                StockCardResponse::getSiteCode,
                                Comparator.nullsLast(Comparator.naturalOrder())));
        return result;
    }

    private static Instant toInstant(Object val) {
        if (val instanceof Timestamp ts) return ts.toInstant();
        if (val instanceof Instant i) return i;
        return Instant.EPOCH;
    }
}
