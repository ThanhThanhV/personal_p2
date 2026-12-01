package com.xdp.inv.mcp.dto;

/**
 * Kết quả có cấu trúc; lỗi tra cứu không được biến thành số tồn bằng không.
 */
public record InvToolResult<T>(
        Status status,
        String message,
        T data
) {
    public enum Status {
        /**
         * Dữ liệu hợp lệ; trang rỗng không tự có nghĩa số tồn bằng không.
         */
        SUCCESS,
        /**
         * Caller cần bổ sung hoặc xác nhận lựa chọn trước khi tra số liệu.
         */
        NEEDS_CLARIFICATION,
        /**
         * Không resolve đủ mã trong công ty hiện tại.
         */
        NO_MATCH,
        /**
         * Bộ lọc không hợp lệ hoặc vượt giới hạn truy vấn chat.
         */
        INVALID_FILTER,
        /**
         * Thiếu danh tính xác thực hoặc không đủ quyền dữ liệu.
         */
        FORBIDDEN,
        /**
         * Service nghiệp vụ từ chối truy vấn, ví dụ dữ liệu/checkpoint chưa đủ.
         */
        BUSINESS_ERROR,
        /**
         * Không thể lấy dữ liệu từ hạ tầng/service; không thay lỗi bằng số không.
         */
        UPSTREAM_UNAVAILABLE
    }
}
