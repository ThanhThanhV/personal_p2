package com.xdp.inv.mcp.dto;

import java.util.List;

/**
 * totalElements luôn thuộc cùng bộ lọc với content; không dùng trang để suy ra tổng số lượng.
 */
public record InvChatPage<T>(
        List<T> content,
        int page,
        int size,
        long totalElements,
        boolean hasMore
) {
    /**
     * Tạo trang bất biến và tính hasMore từ tổng số dòng cùng bộ lọc; không tính tổng số lượng nghiệp vụ.
     */
    public static <T> InvChatPage<T> of(
            List<T> rows,
            int page,
            int size,
            long total
    ) {
        return new InvChatPage<>(List.copyOf(rows), page, size, total, (long) page * size + rows.size() < total);
    }
}
