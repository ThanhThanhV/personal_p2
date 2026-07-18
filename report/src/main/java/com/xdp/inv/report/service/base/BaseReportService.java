package com.xdp.inv.report.service.base;

import com.xdp.inv.report.dto.request.BaseReportRequest;
import com.xdp.inv.report.repository.base.ReportQuery;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

public abstract class BaseReportService {

    protected ReportQuery resolveQuery(BaseReportRequest request) {
        LocalDate fromDate;
        LocalDate toDate;

        if (request.getReportDate() != null) {
            fromDate = request.getReportDate();
            toDate = request.getReportDate();
        } else {
            LocalDate today = LocalDate.now();
            fromDate = request.getFromDate() != null
                    ? request.getFromDate()
                    : today.withDayOfYear(1);
            toDate = request.getToDate() != null ? request.getToDate() : today;
        }

        if (fromDate.isAfter(toDate)) {
            throw new IllegalArgumentException("fromDate must not be after toDate");
        }

        ZoneId zoneId = ZoneId.systemDefault();
        String period = fromDate.getYear() == toDate.getYear()
                && fromDate.getMonth() == toDate.getMonth()
                ? fromDate.format(DateTimeFormatter.ofPattern("yyyyMM"))
                : fromDate + "_" + toDate;

        return ReportQuery.builder()
                .fromDate(fromDate)
                .toDate(toDate)
                .startTime(fromDate.atStartOfDay(zoneId).toInstant())
                .endTime(toDate.plusDays(1).atStartOfDay(zoneId).toInstant())
                .period(period)
                .siteCodes(normalizeCodes(request.getSiteCodes()))
                .warehouseCodes(normalizeCodes(request.getWarehouseCodes()))
                .itemCodes(normalizeCodes(request.getItemCodes()))
                .lotCodes(Set.of())
                .transactionCodes(Set.of())
                .build();
    }

    protected Set<String> normalizeCodes(Set<String> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }

        Set<String> result = new LinkedHashSet<>();
        values.stream()
                .filter(Objects::nonNull)
                .map(String::trim)
                .filter(value -> !value.isEmpty())
                .forEach(result::add);
        return result;
    }

    protected Pageable normalizePageable(Pageable pageable) {
        int page = pageable != null && pageable.isPaged() ? Math.max(pageable.getPageNumber(), 0) : 0;
        int requestedSize = pageable != null && pageable.isPaged() ? pageable.getPageSize() : 20;
        int size = Math.min(Math.max(requestedSize, 1), 500);
        return PageRequest.of(page, size);
    }

}
