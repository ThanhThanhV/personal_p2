package com.xdp.inv.mcp.utils;

import com.xdp.inv.mcp.constant.InvMfeConstants;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Hàm thuần dựng link bằng ID đã đọc qua quyền; encode từng giá trị, không nhận URL tùy ý từ chat.
 */
public final class InvMfeLinkUtils {
    private InvMfeLinkUtils() {
    }

    public static String build(String registryKey, String openMode, String application, Long id, String code) {
        if (id == null || id <= 0 || registryKey == null || registryKey.isBlank()
                || application == null || application.isBlank()) {
            return null;
        }
        String mode = openMode == null || openMode.isBlank() ? InvMfeConstants.DEFAULT_OPEN_MODE : openMode;
        if (!InvMfeConstants.OPEN_MODES.contains(mode)) {
            return null;
        }
        StringBuilder link = new StringBuilder(InvMfeConstants.OPEN_URI).append(encode(registryKey.strip()))
                .append("&openMode=").append(encode(mode)).append("&id=").append(id)
                .append("&app=").append(encode(application));
        if (code != null && !code.isBlank()) {
            link.append("&refCode=").append(encode(code));
        }
        return link.toString();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
