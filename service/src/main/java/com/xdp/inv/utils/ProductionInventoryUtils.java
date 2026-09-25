package com.xdp.inv.utils;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * Ham tien ich dung chung cho cac luong kho lien ket lenh san xuat.
 *
 * <p>Chi dat cac ham thuan tuy vao day: khong truy cap database, khong phu
 * thuoc Spring va khong chua nghiep vu rieng cua GI, GR hay import.</p>
 */
public final class ProductionInventoryUtils {

    private static final long HASH_MULTIPLIER = 0x9E3779B97F4A7C15L;
    private static final long MIX_MULTIPLIER = 0xff51afd7ed558ccdL;

    private ProductionInventoryUtils() {
    }

    /** Tra ve so khong neu gia tri null hoac am. */
    public static BigDecimal nonNegative(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value.max(BigDecimal.ZERO);
    }

    /** So sanh don vi khong phan biet hoa thuong va khoang trang dau/cuoi. */
    public static boolean sameUnit(String expected, String actual) {
        return hasText(expected)
                && hasText(actual)
                && expected.trim().equalsIgnoreCase(actual.trim());
    }

    /** Chuan hoa ma nghiep vu/ma tham chieu de doi chieu khong phan biet hoa thuong. */
    public static String normalizeCode(String value) {
        return value == null ? null : value.trim().toUpperCase(Locale.ROOT);
    }

    /**
     * Tao khoa PostgreSQL advisory lock thong nhat cho moi luong cua cung LSX.
     * Cung cap cong ty va LSX phai tao cung mot khoa de GI/GR khong doc du lieu
     * dong thoi va vuot so luong con lai.
     */
    public static long productionOrderLockKey(Long companyId, Long productionOrderId) {
        long value = (companyId == null ? 0L : companyId) * HASH_MULTIPLIER
                + (productionOrderId == null ? 0L : productionOrderId);
        value ^= value >>> 33;
        value *= MIX_MULTIPLIER;
        value ^= value >>> 33;
        return value;
    }

    private static boolean hasText(String value) {
        return value != null && !value.trim().isEmpty();
    }
}
