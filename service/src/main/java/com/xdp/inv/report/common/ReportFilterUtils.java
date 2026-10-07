package com.xdp.inv.report.common;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Chuẩn hóa danh sách filter native query; sentinel giữ SQL ổn định khi không lọc. */
public final class ReportFilterUtils {

    public static final List<Long> ALL_IDS = List.of(-1L);
    public static final List<String> ALL_TEXT = List.of("#");

    private ReportFilterUtils() {}

    public static List<Long> ids(List<Long> values) {
        if (values == null) return ALL_IDS;
        List<Long> result = values.stream().filter(Objects::nonNull).distinct().toList();
        return result.isEmpty() ? ALL_IDS : result;
    }

    public static List<String> upperText(List<String> values) {
        return text(values, true);
    }

    public static List<String> text(List<String> values) {
        return text(values, false);
    }

    private static List<String> text(List<String> values, boolean uppercase) {
        if (values == null) return ALL_TEXT;
        List<String> result =
                values.stream()
                        .filter(Objects::nonNull)
                        .map(String::trim)
                        .filter(value -> !value.isEmpty())
                        .map(value -> uppercase ? value.toUpperCase(Locale.ROOT) : value)
                        .distinct()
                        .toList();
        return result.isEmpty() ? ALL_TEXT : result;
    }
}
