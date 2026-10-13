package com.xdp.scm_inv.sdk.utils;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Quy đổi ngày HSD theo Asia/Ho_Chi_Minh, dùng được hết ngày ghi trên sản phẩm.
 * Lưu timestamp loại trừ tại 00:00 ngày kế tiếp; không đổi timestamp legacy ngầm.
 * Utility không quyết định Item có bắt buộc HSD hoặc operation nào được miễn kiểm tra.
 */
public final class ExpiryDates {

    public static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    private ExpiryDates() {
    }

    public static LocalDate date(Instant value) {
        return value == null ? null : value.atZone(ZONE).toLocalDate();
    }

    /** Ví dụ ngày HSD 31/10/2026 lưu mốc hết hạn 01/11/2026 00:00 tại Việt Nam. */
    public static Instant boundary(LocalDate value) {
        return value.plusDays(1).atStartOfDay(ZONE).toInstant();
    }

    /** Cộng ngày lịch, không cộng số giây hoặc dùng shelfLife làm số ngày HSD. */
    public static Instant calculate(Instant value, int days) {
        if (days <= 0) {
            throw new IllegalArgumentException("Expiry days must be positive");
        }
        return boundary(date(value).plusDays(days));
    }

    /** Null giữ semantics legacy/không quản lý; ngày bắt buộc được guard receipt kiểm tra riêng. */
    public static boolean usable(Instant expiry, Instant time) {
        return expiry == null || expiry.isAfter(time);
    }
}
