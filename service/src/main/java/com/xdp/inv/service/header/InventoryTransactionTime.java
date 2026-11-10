package com.xdp.inv.service.header;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import com.xdp.scm_inv.sdk.utils.DateUtils;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Locale;
import java.util.Set;

public final class InventoryTransactionTime {

    private static final Set<String> CURRENT_TIME_FAMILIES = Set.of(
            TransactionType.GI.getValue(), TransactionType.ADJ.getValue(), TransactionType.TRANSFER.getValue());

    private InventoryTransactionTime() {
    }

    public static Instant fillMidnight(Instant requested, Instant now, String transactionType) {
        if (transactionType == null) {
            return requested;
        }
        String normalizedType = transactionType.toUpperCase(Locale.ROOT);
        String family = normalizedType.split("-", 2)[0];
        // GR giữ nguyên thời điểm nguồn; INV_TRN/INV-TRN là alias cấu hình của TRANSFER.
        if (CURRENT_TIME_FAMILIES.contains(family)
                || normalizedType.startsWith(TransactionType.INV_TRN.name())
                || normalizedType.startsWith(TransactionType.INV_TRN.getValue())) {
            return fillMidnight(requested, now);
        }
        return requested;
    }

    public static Instant fillMidnight(Instant requested, Instant now) {
        if (requested == null) {
            return null;
        }
        ZonedDateTime date = requested.atZone(DateUtils.DEFAULT_ZONE_ID);
        if (!LocalTime.MIDNIGHT.equals(date.toLocalTime())) {
            return requested;
        }
        LocalTime time = now.atZone(DateUtils.DEFAULT_ZONE_ID).toLocalTime().truncatedTo(ChronoUnit.SECONDS);
        return date.toLocalDate().atTime(time).atZone(DateUtils.DEFAULT_ZONE_ID).toInstant();
    }
}
