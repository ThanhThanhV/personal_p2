package com.xdp.inv.report.inventory.service;

import com.xdp.inv.report.inventory.dto.InventoryBalanceReportRequest;
import com.xdp.inv.report.inventory.dto.InventoryBalanceReportResponse;
import com.xdp.inv.report.inventory.dto.InventoryBalanceScope;
import com.xdp.inv.report.inventory.dto.InventoryBalanceSort;
import com.xdp.inv.report.inventory.repository.InventoryBalanceReportCustomRepo;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

@Service
@RequiredArgsConstructor
@Slf4j
public class InventoryBalanceReportService {

    private final InventoryBalanceReportCustomRepo repository;
    private final InventoryBalanceRealtimeReportService realtimeReportService;
    private final InventoryBalanceUnitEnricher unitEnricher;

    public InventoryBalanceReportResponse search(
            Long companyId, InventoryBalanceReportRequest request, Integer page, Integer size
    ) {
        long startedAt = System.nanoTime();
        validateCompany(companyId);
        InventoryBalanceReportRequest criteria = request == null ? new InventoryBalanceReportRequest() : request;
        criteria.setPage(page == null ? 0 : page);
        criteria.setSize(size == null ? 50 : size);
        normalizePagingAndSort(criteria);
        Period period = resolvePeriod(companyId, criteria.getFromMonth(), criteria.getToMonth(),
                Boolean.TRUE.equals(criteria.getIncludeRealtime()));

        if (Boolean.TRUE.equals(criteria.getIncludeRealtime())
                && !period.toMonth().isAfter(LocalDate.now().withDayOfMonth(1))) {
            Instant asOf = criteria.getAsOf() == null ? Instant.now() : criteria.getAsOf();
            return realtimeReportService.search(companyId, period.fromMonth(), period.toMonth(), asOf, criteria);
        }

        InventoryBalanceReportCustomRepo.SearchResult result = repository.search(
                companyId, period.fromMonth(), period.toMonth(), criteria);
        int totalPages = result.totalElements() == 0
                ? 0 : (int) Math.ceil((double) result.totalElements() / criteria.getSize());
        long requestedMonthCount = ChronoUnit.MONTHS.between(period.fromMonth(), period.toMonth()) + 1;
        boolean completePeriod = result.includedMonthCount() == requestedMonthCount
                && period.fromMonth().equals(result.dataFromMonth())
                && period.toMonth().equals(result.dataToMonth());
        var enrichedRows = unitEnricher.enrich(companyId, result.rows());
        InventoryBalanceReportResponse response = new InventoryBalanceReportResponse(
                period.fromMonth(), period.toMonth(),
                result.dataFromMonth(), result.dataToMonth(), result.includedMonthCount(), completePeriod,
                result.dataClosedAt(), result.sourceLastModifiedAt(), result.staleData(),
                false, null,
                criteria.getScope(), result.total(), enrichedRows,
                criteria.getPage(), criteria.getSize(), result.totalElements(), totalPages);
        log.info("Inventory balance report companyId={}, period={}..{}, scope={}, page={}, size={}, "
                        + "pageRows={}, totalRows={}, completePeriod={}, staleData={}, elapsedMs={}",
                companyId, period.fromMonth(), period.toMonth(), criteria.getScope(),
                criteria.getPage(), criteria.getSize(), result.rows().size(), result.totalElements(),
                completePeriod, result.staleData(), (System.nanoTime() - startedAt) / 1_000_000);
        return response;
    }

    private Period resolvePeriod(
            Long companyId, LocalDate requestedFrom, LocalDate requestedTo, boolean includeRealtime
    ) {
        LocalDate fromMonth = requestedFrom;
        LocalDate toMonth = requestedTo;
        if (fromMonth == null && toMonth == null) {
            if (includeRealtime) {
                LocalDate currentMonth = LocalDate.now().withDayOfMonth(1);
                return new Period(currentMonth, currentMonth);
            }
            LocalDate latestMonth = repository.findLatestClosedMonth(companyId);
            LocalDate fallback = LocalDate.now().minusMonths(1).withDayOfMonth(1);
            fromMonth = latestMonth == null ? fallback : latestMonth;
            toMonth = fromMonth;
        } else if (fromMonth == null) {
            fromMonth = toMonth;
        } else if (toMonth == null) {
            toMonth = fromMonth;
        }
        fromMonth = fromMonth.withDayOfMonth(1);
        toMonth = toMonth.withDayOfMonth(1);
        if (fromMonth.isAfter(toMonth)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inventory_balance_report_invalid_period);
        }
        return new Period(fromMonth, toMonth);
    }

    private void normalizePagingAndSort(InventoryBalanceReportRequest criteria) {
        if (criteria.getScope() == null) criteria.setScope(InventoryBalanceScope.WAREHOUSE);
        if (criteria.getPage() == null) criteria.setPage(0);
        if (criteria.getSize() == null) criteria.setSize(50);
        if (criteria.getSortBy() == null) criteria.setSortBy(InventoryBalanceSort.ITEM_CODE);
        if (criteria.getSortDirection() == null || criteria.getSortDirection().isBlank()) {
            criteria.setSortDirection("ASC");
        } else {
            String direction = criteria.getSortDirection().trim().toUpperCase(Locale.ROOT);
            if (!"ASC".equals(direction) && !"DESC".equals(direction)) {
                throw new BusinessException(
                        ApplicationConstants.ValidationCode.inventory_balance_report_invalid_sort_direction);
            }
            criteria.setSortDirection(direction);
        }
    }

    private void validateCompany(Long companyId) {
        if (companyId == null || companyId <= 0) {
            throw new BusinessException(ApplicationConstants.ValidationCode.inventory_balance_report_company_required);
        }
    }

    private record Period(LocalDate fromMonth, LocalDate toMonth) {
    }
}
