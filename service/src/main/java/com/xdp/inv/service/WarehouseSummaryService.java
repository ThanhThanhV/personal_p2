/*
package com.xdp.inv.service;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.ItemWarehouseHistory;
import com.xdp.inv.model.WarehouseSummary;
import com.xdp.inv.repository.InvHeaderRepo;
import com.xdp.inv.repository.ItemWarehouseHistoryRepo;
import com.xdp.inv.repository.WarehouseSummaryRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.CompareUtil;
import com.xdp.scm_inv.sdk.dto.response.WarehouseSummaryResponse;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.Stream;

@Service
@RequiredArgsConstructor
public class WarehouseSummaryService {

    private final WarehouseSummaryRepo repo;
    private final ItemWarehouseHistoryRepo itemWarehouseHistoryRepo;
    private final InvHeaderRepo invHeaderRepo;

    private static final String INCREASE = "INCREASE";
    private static final String DECREASE = "DECREASE";
    private static final DateTimeFormatter MONTH_FORMAT = DateTimeFormatter.ofPattern("MM-yyyy");

    @Transactional(readOnly = true)
    public List<WarehouseSummaryResponse> getWarehouseSummary(
            RequestContext context,
            BasicSearch search
    ) {
        try (Stream<WarehouseSummaryResponse> stream =
                     repo.getWarehouseSummaryBySiteAndMonth(
                             context.getCompanyId(),
                             search.getSiteCode(),
                             search.getFromDate(),
                             search.getToDate()
                     )) {
            return stream.toList();
        }
    }

    @Transactional
    public void summaryWarehouse(Long companyId, List<Long> historyIds) {
        List<ItemWarehouseHistory> histories = itemWarehouseHistoryRepo.findByCompanyIdAndIdIn(companyId, historyIds);
        if (histories.isEmpty()) return;
        processSummary(companyId, histories);
    }

    @Transactional
    public void mirageDataByHistory(Long companyId) {
        List<ItemWarehouseHistory> histories = itemWarehouseHistoryRepo.findByCompanyId(companyId);
        if (histories.isEmpty()) return;

        processSummary(companyId, histories);
    }


    private void processSummary(Long companyId, List<ItemWarehouseHistory> histories) {
        Set<Long> headerIds = histories.stream().map(ItemWarehouseHistory::getInvHeaderId).collect(Collectors.toSet());
        List<InvHeader> headers = invHeaderRepo.findByCompanyIdAndIdIn(companyId, headerIds)
                .sorted(Comparator.comparing(InvHeader::getTransDate))
                .toList();

        if (headers.isEmpty()) return;

        Map<Long, String> headerMonthMap = headers.stream().collect(Collectors.toMap(InvHeader::getId,
                h -> DateUtils.formatDate(h.getTransDate(), "MM-yyyy")));

        List<String> months = headerMonthMap.values().stream().distinct().sorted(Comparator.comparing(
                m -> YearMonth.parse(m, MONTH_FORMAT))).toList();

        Map<String, List<ItemWarehouseHistory>> historiesByKey = histories.stream().collect(Collectors.groupingBy(this::buildKey));

        Set<Long> siteIds = histories.stream().map(ItemWarehouseHistory::getSiteId).collect(Collectors.toSet());
        Set<Long> warehouseIds = histories.stream().map(ItemWarehouseHistory::getWarehouseId).collect(Collectors.toSet());
        Set<Long> itemIds = histories.stream().map(ItemWarehouseHistory::getItemId).collect(Collectors.toSet());

        List<WarehouseSummary> existing = repo.getByIn(companyId, siteIds, warehouseIds, itemIds, months);

        Map<String, WarehouseSummary> summaryIndex = existing.stream().collect(Collectors.toMap(
                s -> buildKey(s.getSiteCode(), s.getWarehouseCode(), s.getItemCode(), s.getMonth()),
                s -> s));

        List<WarehouseSummary> toSave = new ArrayList<>();

        for (String month : months) {
            String prevMonth = previousMonth(month);
            for (Map.Entry<String, List<ItemWarehouseHistory>> entry : historiesByKey.entrySet()) {
                String keyPrefix = entry.getKey();

                List<ItemWarehouseHistory> historiesOfMonth = entry.getValue().stream().filter(h -> CompareUtil.compare(
                        headerMonthMap.get(h.getInvHeaderId()), month)).toList();

                WarehouseSummary prevSummary = summaryIndex.get(keyPrefix + "-" + prevMonth);
                WarehouseSummary summary = summaryIndex.get(keyPrefix + "-" + month);

                if (historiesOfMonth.isEmpty()) {
                    if (prevSummary == null) continue;
                    if (summary == null) {
                        summary = createFromPrev(companyId, prevSummary, month);
                    }

                    toSave.add(summary);
                    summaryIndex.put(keyPrefix + "-" + month, summary);
                    continue;
                }

                ItemWarehouseHistory first = historiesOfMonth.getFirst();

                if (summary == null) {
                    summary = WarehouseSummary.of(companyId, first.getSiteCode(), first.getWarehouseCode(), first.getItemCode(), first.getUnit(), 0D, month);
                    double opening = prevSummary != null ? prevSummary.getQuantity() : 0D;
                    summary.setInitialQuantity(opening);
                    summary.setQuantity(opening);
                }

                double in = summary.getImportQuantity(), out = summary.getExportQuantity(), quantity = summary.getQuantity();

                for (ItemWarehouseHistory h : historiesOfMonth) {
                    if (CompareUtil.compare(h.getCommand(), INCREASE)) {
                        in += h.getQuantity();
                        quantity += h.getQuantity();
                    } else if (CompareUtil.compare(h.getCommand(), DECREASE)) {
                        out += h.getQuantity();
                        quantity -= h.getQuantity();
                    }
                }

                summary.setImportQuantity(in);
                summary.setExportQuantity(out);
                summary.setQuantity(quantity);

                toSave.add(summary);
                summaryIndex.put(keyPrefix + "-" + month, summary);
            }
        }

        if (!toSave.isEmpty()) {
            repo.saveAll(toSave);
        }
    }


    private WarehouseSummary createFromPrev(Long companyId, WarehouseSummary prev, String month) {
        WarehouseSummary s = WarehouseSummary.of(companyId, prev.getSiteCode(), prev.getWarehouseCode(), prev.getItemCode(), prev.getUnit(),
                prev.getQuantity(), month);
        s.setInitialQuantity(prev.getQuantity());
        s.setImportQuantity(0D);
        s.setExportQuantity(0D);
        return s;
    }

    private String buildKey(ItemWarehouseHistory h) {
        return h.getSiteCode() + "-" + h.getWarehouseCode() + "-" + h.getItemCode();
    }

    private String buildKey(Long siteId, Long warehouseId, Long itemId, String month) {
        return siteId + "-" + warehouseId + "-" + itemId + "-" + month;
    }

    private String previousMonth(String month) {
        return YearMonth.parse(month, MONTH_FORMAT).minusMonths(1).format(MONTH_FORMAT);
    }
}
*/
