package com.xdp.inv.mcp.utils;

import com.xdp.inv.mcp.constant.InvMcpConstants;

import java.util.Arrays;
import java.util.Comparator;

/**
 * Xếp hạng trong tập ứng viên có giới hạn từ MD, không tải toàn bộ danh mục để sửa lỗi gõ.
 */
public final class InvSearchUtils {
    private InvSearchUtils() {
    }

    /**
     * Điểm nhỏ ưu tiên cao: mã chính xác, tên chính xác, chứa từ khóa, rồi khoảng cách ký tự; không phải xác suất đúng.
     */
    public static int score(
            String query,
            String code,
            String name
    ) {
        String key = InvToolInputUtils.searchKey(query);
        String codeKey = InvToolInputUtils.searchKey(code);
        String nameKey = InvToolInputUtils.searchKey(name);
        if (key.equals(codeKey)) {
            return 0;
        }
        if (key.equals(nameKey)) {
            return 1;
        }
        if (codeKey.contains(key) || nameKey.contains(key)) {
            return 2;
        }
        return 3 + Math.min(distance(key, codeKey), distance(key, nameKey));
    }

    /**
     * Rút một tiền tố từ khóa để tìm thêm ứng viên MD có giới hạn; không dùng kết quả này làm mã nghiệp vụ.
     */
    public static String anchor(String query) {
        String token = Arrays.stream(InvToolInputUtils.searchKey(query).split(" "))
                .max(Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder()))
                .orElse("");
        return token.substring(0, Math.min(token.length(), InvMcpConstants.Limits.ANCHOR_PREFIX_LENGTH));
    }

    private static int distance(String left, String right) {
        // Metadata dài không làm chi phí tính khoảng cách tăng không giới hạn.
        String bounded = right.substring(0, Math.min(right.length(), InvMcpConstants.Limits.MAX_TEXT_LENGTH));
        int[] previous = new int[bounded.length() + 1];
        for (int index = 0; index < previous.length; index++) {
            previous[index] = index;
        }
        for (int row = 1; row <= left.length(); row++) {
            int[] current = new int[bounded.length() + 1];
            current[0] = row;
            for (int column = 1; column <= bounded.length(); column++) {
                current[column] = Math.min(Math.min(current[column - 1] + 1, previous[column] + 1),
                        previous[column - 1] + (left.charAt(row - 1) == bounded.charAt(column - 1) ? 0 : 1));
            }
            previous = current;
        }
        return previous[bounded.length()];
    }
}
