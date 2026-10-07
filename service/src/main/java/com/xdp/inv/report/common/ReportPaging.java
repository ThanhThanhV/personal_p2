package com.xdp.inv.report.common;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiFunction;

/** Tiện ích phân trang và đánh số dòng dùng chung cho các báo cáo. */
public final class ReportPaging {

    private ReportPaging() { }

    public static int page(Integer page) {
        return page == null ? 0 : Math.max(0, page);
    }

    public static int size(Integer size) {
        return size == null ? 50 : Math.max(1, size);
    }

    public static int totalPages(int totalElements, int size) {
        return totalElements == 0 ? 0 : (totalElements + size - 1) / size;
    }

    public static <T, R> List<R> pageWithSequence(List<T> rows, int page, int size,
                                                    BiFunction<T, Integer, R> mapper) {
        int from = (int) Math.min((long) page * size, rows.size());
        int to = Math.min(from + size, rows.size());
        List<R> content = new ArrayList<>(to - from);
        for (int index = from; index < to; index++) {
            content.add(mapper.apply(rows.get(index), index + 1));
        }
        return content;
    }
}
