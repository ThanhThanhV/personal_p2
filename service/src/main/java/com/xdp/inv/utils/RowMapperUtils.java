package com.xdp.inv.utils;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDateTime;

public class RowMapperUtils {

    private static Object get(Object[] r, int i) {
        return (r != null && i >= 0 && i < r.length) ? r[i] : null;
    }

    public static Long getLong(Object[] r, int i) {
        Object v = get(r, i);
        if (v == null) return null;
        if (v instanceof Number) return ((Number) v).longValue();
        return Long.parseLong(v.toString());
    }

    public static Integer getInt(Object[] r, int i) {
        Object v = get(r, i);
        if (v == null) return null;
        if (v instanceof Number) return ((Number) v).intValue();
        return Integer.parseInt(v.toString());
    }

    public static String getString(Object[] r, int i) {
        Object v = get(r, i);
        return v != null ? v.toString() : null;
    }

    public static BigDecimal getBigDecimal(Object[] r, int i) {
        Object v = get(r, i);
        if (v == null) return null;
        if (v instanceof BigDecimal) return (BigDecimal) v;
        if (v instanceof Number) return new BigDecimal(((Number) v).toString());
        return new BigDecimal(v.toString());
    }

    public static LocalDateTime getDateTime(Object[] r, int i) {
        Object v = get(r, i);
        if (v == null) return null;

        if (v instanceof Timestamp) {
            return ((Timestamp) v).toLocalDateTime();
        }
        if (v instanceof LocalDateTime) {
            return (LocalDateTime) v;
        }
        if (v instanceof java.time.Instant) {
            return ((java.time.Instant) v).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime();
        }
        if (v instanceof String) {
            String s = (String) v;
            if (s.endsWith("Z") || s.contains("+")) {
                return java.time.Instant.parse(s).atZone(java.time.ZoneId.systemDefault()).toLocalDateTime();
            }
            if (s.length() == 10) {
                return java.time.LocalDate.parse(s).atStartOfDay();
            }
            return LocalDateTime.parse(s);
        }
        throw new IllegalArgumentException("Cannot convert to LocalDateTime (" + v.getClass().getName() + "): " + v);
    }

    public static Boolean getBoolean(Object[] r, int i) {
        Object v = get(r, i);
        if (v == null) return null;

        if (v instanceof Boolean) return (Boolean) v;
        if (v instanceof Number) return ((Number) v).intValue() != 0;

        String s = v.toString().toLowerCase();
        return s.equals("true") || s.equals("1") || s.equals("y");
    }

}