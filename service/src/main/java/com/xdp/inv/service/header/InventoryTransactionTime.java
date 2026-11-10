package com.xdp.inv.service.header;

import com.xdp.scm_inv.sdk.utils.DateUtils;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;

public final class InventoryTransactionTime {

    private InventoryTransactionTime() {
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
