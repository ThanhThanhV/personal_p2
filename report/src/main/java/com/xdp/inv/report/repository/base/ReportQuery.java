package com.xdp.inv.report.repository.base;

import lombok.Builder;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Set;

@Builder
public record ReportQuery(
        LocalDate fromDate,
        LocalDate toDate,
        Instant startTime,
        Instant endTime,
        String period,
        Set<String> siteCodes,
        Set<String> warehouseCodes,
        Set<String> itemCodes,
        Set<String> lotCodes,
        Set<String> transactionCodes,
        Boolean canceled
) {

    public ReportQuery {
        siteCodes = emptyIfNull(siteCodes);
        warehouseCodes = emptyIfNull(warehouseCodes);
        itemCodes = emptyIfNull(itemCodes);
        lotCodes = emptyIfNull(lotCodes);
        transactionCodes = emptyIfNull(transactionCodes);
    }

    public ReportQuery withHistoryFilters(
            Set<String> lotCodes,
            Set<String> transactionCodes,
            Boolean canceled
    ) {
        return new ReportQuery(
                fromDate, toDate, startTime, endTime, period,
                siteCodes, warehouseCodes, itemCodes,
                lotCodes, transactionCodes, canceled
        );
    }

    private static Set<String> emptyIfNull(Set<String> values) {
        return values == null ? Set.of() : Set.copyOf(values);
    }
}
