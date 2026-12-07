package com.xdp.inv.mcp.utils;

import com.xdp.inv.mcp.constant.InvMcpConstants;
import com.xdp.inv.mcp.support.InvToolProblem;
import org.springframework.data.domain.PageRequest;

import java.text.Normalizer;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Giới hạn và chuẩn hóa tại biên MCP, không đổi contract của các API nghiệp vụ cũ.
 */
public final class InvToolInputUtils {

    private InvToolInputUtils() {
    }

    /**
     * Tạo trang truy vấn chat sau khi áp dụng giới hạn chung; không sửa Pageable của API cũ.
     *
     * @param page trang từ 0, null dùng mặc định
     * @param size số dòng, null dùng mặc định; không tự cắt giá trị vượt giới hạn
     * @return trang hợp lệ hoặc ném InvToolProblem nếu đầu vào không hợp lệ
     */
    public static PageRequest page(Integer page, Integer size) {
        int number = page == null ? InvMcpConstants.Limits.DEFAULT_PAGE : page;
        int limit = size == null ? InvMcpConstants.Limits.DEFAULT_SIZE : size;
        if (number < 0 || number > InvMcpConstants.Limits.MAX_PAGE || limit < 1 ||
                limit > InvMcpConstants.Limits.MAX_SIZE) {
            throw InvToolProblem.invalid();
        }
        return PageRequest.of(number, limit);
    }

    /**
     * Chuẩn hóa Unicode/khoảng trắng và chặn sentinel có thể biến từ khóa thành query không giới hạn.
     */
    public static String text(String value, boolean required) {
        String normalized = value == null ? null : Normalizer.normalize(value, Normalizer.Form.NFC)
                .strip().replaceAll(InvMcpConstants.SearchPatterns.WHITESPACE, " ");
        if (normalized == null || normalized.isEmpty()) {
            if (required) {
                throw InvToolProblem.invalid();
            }
            return null;
        }
        // Không để sentinel của API cũ hoặc wildcard SQL biến tìm kiếm chat thành query không giới hạn.
        if (normalized.length() > InvMcpConstants.Limits.MAX_TEXT_LENGTH
                || normalized.matches(InvMcpConstants.SearchPatterns.UNBOUNDED_TEXT)
                || normalized.codePoints().anyMatch(Character::isISOControl)) {
            throw InvToolProblem.invalid();
        }
        return normalized;
    }

    /**
     * Kiểm một mã chính xác; giữ nguyên dấu phân cách và chữ hoa/thường của mã nghiệp vụ.
     */
    public static String code(String value) {
        return codes(Set.of(value == null ? "" : value), true).iterator().next();
    }

    /**
     * Kiểm đủ tập mã trước khi resolve danh mục; không loại bỏ mã sai/rỗng để trả kết quả một phần.
     * Tập rỗng chỉ hợp lệ khi bộ lọc không bắt buộc; không có nghĩa được phép bỏ scope phân quyền.
     */
    public static Set<String> codes(Set<String> values, boolean required) {
        if (values == null || values.isEmpty()) {
            if (required) {
                throw InvToolProblem.invalid();
            }
            return Set.of();
        }
        if (values.size() > InvMcpConstants.Limits.MAX_CODES) {
            throw InvToolProblem.invalid();
        }
        Set<String> result = new LinkedHashSet<>();
        for (String value : values) {
            // Mã nghiệp vụ giữ nguyên dấu phân cách hợp lệ, kể cả underscore.
            if (value == null || value.isBlank() || value.length() > InvMcpConstants.Limits.MAX_TEXT_LENGTH ||
                    InvMcpConstants.UNFILTERED_TEXT.equals(value.strip())
                    || value.indexOf('%') >= 0 || value.indexOf('\\') >= 0
                    || value.codePoints().anyMatch(Character::isISOControl)) {
                throw InvToolProblem.invalid();
            }
            result.add(value.strip());
        }
        return result;
    }

    /**
     * Đọc mốc ISO-8601 có offset; chuỗi ngày hoặc giờ không timezone bị từ chối, không tự suy diễn.
     */
    public static Instant instant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException exception) {
            throw InvToolProblem.invalid();
        }
    }

    /**
     * Kiểm thứ tự hai mốc đã có; không đổi quy tắc inclusive/exclusive của từng nghiệp vụ.
     */
    public static void range(Instant from, Instant to) {
        if (from != null && to != null && !from.isBefore(to)) {
            throw InvToolProblem.invalid();
        }
    }

    /**
     * Kỳ inclusive cho chứng từ/lịch sử chấp nhận hai mốc bằng nhau; khác cửa sổ HSD (from,to].
     */
    public static void inclusiveRange(Instant from, Instant to) {
        if (from != null && to != null && from.isAfter(to)) {
            throw InvToolProblem.invalid();
        }
    }

    /**
     * Đọc ngày lịch yyyy-MM-dd cho báo cáo cuối ngày; việc đổi sang Instant thuộc service báo cáo gốc.
     */
    public static LocalDate date(String value) {
        try {
            return LocalDate.parse(value == null ? "" : value);
        } catch (DateTimeParseException exception) {
            throw InvToolProblem.invalid();
        }
    }

    /**
     * Yêu cầu đủ hai mốc và giới hạn độ dài kỳ để truy vấn lịch sử có phạm vi xác định.
     */
    public static void historyRange(Instant from, Instant to) {
        inclusiveRange(from, to);
        if (from == null || to == null
                || Duration.between(from, to).compareTo(InvMcpConstants.Limits.MAX_HISTORY_PERIOD) > 0) {
            throw InvToolProblem.invalid();
        }
    }

    /**
     * Tạo khóa xếp hạng không dấu; không thay mã gốc được gửi vào truy vấn lấy số liệu.
     */
    public static String searchKey(String value) {
        if (value == null) {
            return "";
        }
        return Normalizer.normalize(value, Normalizer.Form.NFD)
                .replaceAll(InvMcpConstants.SearchPatterns.COMBINING_MARKS, "")
                .replace('đ', 'd')
                .replace('Đ', 'D')
                .toLowerCase(Locale.ROOT)
                .strip()
                .replaceAll(InvMcpConstants.SearchPatterns.WHITESPACE, " ");
    }
}
