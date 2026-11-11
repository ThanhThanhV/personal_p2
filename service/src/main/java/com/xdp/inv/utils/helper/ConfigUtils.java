package com.xdp.inv.utils.helper;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.List;
import java.util.Objects;

public final class ConfigUtils {

    private ConfigUtils() {
    }

    public static boolean hasManageType(Map<String, Object> config, String type) {
        if (config == null || type == null || type.isEmpty() || !(config.get("manage") instanceof List<?> values)) {
            return false;
        }
        return values.stream().filter(Objects::nonNull).map(Object::toString).anyMatch(type::equals);
    }

    public static BigDecimal scale(BigDecimal value, int scale) {
        return value == null
                ? BigDecimal.ZERO.setScale(scale, RoundingMode.HALF_UP)
                : value.setScale(scale, RoundingMode.HALF_UP);
    }

    public static Double scaleDouble(Double value, int scale) {
        if (value == null) {
            return 0.0;
        }
        return BigDecimal.valueOf(value)
                .setScale(scale, RoundingMode.HALF_UP)
                .doubleValue();
    }

    public static int getInt(Map<String, Object> config, String key, int defaultValue) {
        if (config == null || key == null) {
            return defaultValue;
        }

        Object value = config.get(key);
        if (value == null) {
            return defaultValue;
        }

        if (value instanceof Number number) {
            return number.intValue();
        }

        if (value instanceof String str) {
            str = str.trim();
            if (str.isEmpty()) {
                return defaultValue;
            }

            try {
                return Integer.parseInt(str);
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }

        return defaultValue;
    }

    public static long getLong(Map<String, Object> config, String key, long defaultValue) {
        if (config == null || key == null) {
            return defaultValue;
        }

        Object value = config.get(key);
        if (value == null) {
            return defaultValue;
        }

        if (value instanceof Number number) {
            return number.longValue();
        }

        if (value instanceof String str) {
            str = str.trim();
            if (str.isEmpty()) {
                return defaultValue;
            }

            try {
                return Long.parseLong(str);
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }

        return defaultValue;
    }

    public static BigDecimal getBigDecimal(Map<String, Object> config, String key, BigDecimal defaultValue) {
        if (config == null || key == null) {
            return defaultValue;
        }

        Object value = config.get(key);
        if (value == null) {
            return defaultValue;
        }

        if (value instanceof BigDecimal bigDecimal) {
            return bigDecimal;
        }

        if (value instanceof Number number) {
            return BigDecimal.valueOf(number.doubleValue());
        }

        if (value instanceof String str) {
            str = str.trim();
            if (str.isEmpty()) {
                return defaultValue;
            }

            try {
                return new BigDecimal(str);
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }

        return defaultValue;
    }

    public static boolean getBoolean(Map<String, Object> config, String key, boolean defaultValue) {
        if (config == null || key == null) {
            return defaultValue;
        }

        Object value = config.get(key);
        if (value == null) {
            return defaultValue;
        }

        if (value instanceof Boolean bool) {
            return bool;
        }

        if (value instanceof String str) {
            return Boolean.parseBoolean(str.trim());
        }

        return defaultValue;
    }

    public static String getString(Map<String, Object> config, String key, String defaultValue) {
        if (config == null || key == null) {
            return defaultValue;
        }

        Object value = config.get(key);
        if (value == null) {
            return defaultValue;
        }

        String result = value.toString().trim();
        return result.isEmpty() ? defaultValue : result;
    }
}
