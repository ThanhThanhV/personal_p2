package com.xdp.scm_inv.sdk.utils;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.commons.lang3.ObjectUtils;

import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.Symbol;

public class StringUtils extends org.apache.commons.lang3.StringUtils {

    private static final String DISPLAY_PLACEHOLDER = "—";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    /** Giá trị dùng trong thông báo; không thay đổi mã nghiệp vụ gốc hoặc trim dữ liệu để so khớp. */
    public static String displayOrPlaceholder(String value) {
        return defaultIfBlank(value, DISPLAY_PLACEHOLDER);
    }

    /** Định dạng mã/tên thống nhất cho thông báo của mọi loại chứng từ. */
    public static String displayCodeAndName(String code, String name) {
        return displayOrPlaceholder(code) + " - " + displayOrPlaceholder(name);
    }

    public static List<Map<String, Object>> parseToList(String json) {
        if (ObjectUtils.isEmpty(json)) {
            return Collections.emptyList();
        }

        try {
            return MAPPER.readValue(json, new TypeReference<>() {
            });
        } catch (Exception e) {
            throw new RuntimeException("---> Parse stockUnits error: " + json, e);
        }
    }

    public static String toEntityName(Class<?> clazz) {
        return clazz.getSimpleName()
                .replaceAll("([A-Z])", "_$1")
                .toLowerCase()
                .substring(1);
    }

    public static String replaceFormula(Map<String, Object> mapper, String temp) {
        return replace(mapper, "(", ")", temp);
    }

    public static String replace(Map<String, Object> mapper, String prefix, String suffix, String temp) {
        for (Map.Entry<String, Object> entry : mapper.entrySet()) {
            if (temp.contains(entry.getKey())) {
                StringBuilder buffer = new StringBuilder();
                if (prefix != null) {
                    buffer.append(prefix);
                }
                buffer.append(entry.getValue());
                if (suffix != null) {
                    buffer.append(suffix);
                }
                temp = temp.replaceAll(entry.getKey(), buffer.toString());
            }
        }
        return temp;
    }

    public static String generateSymbolByQuantity(int quantity, String symbol) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < quantity; i++) {
            sb.append(symbol);
            if (i < quantity - 1) {
                sb.append(", ");
            }
        }
        return sb.toString();
    }

    public static String getPart(String key, int index) {
        String[] parts = key.split(Symbol.HASHTAG.getValue());
        if (parts.length > index) {
            String value = parts[index];
            return StringUtils.isBlank(value) || "NULL".equalsIgnoreCase(value) ? "" : value;
        }
        return null;
    }

    public static String[] splitKey(String key, int actualLength) {
        if (ObjectUtils.isEmpty(key)) {
            return new String[Math.max(3, actualLength)];
        }

        // Uu tien tach theo dau '#', neu khong co thi tach theo '/'
        String separator = key.contains(Symbol.HASHTAG.getValue())
                ? Symbol.HASHTAG.getValue()
                : Symbol.SLASH.getValue();

        String[] parts = key.split(Pattern.quote(separator), -1);

        int expectedParts = Math.max(3, actualLength > 0 ? actualLength : parts.length);
        String[] result = new String[expectedParts];

        for (int i = 0; i < expectedParts; i++) {
            result[i] = i < parts.length ? parts[i] : "";
        }

        return result;
    }

    public static boolean isMatch(String profileValue, String inputValue) {
        return isBlankOrNullString(profileValue) || Objects.equals(profileValue, inputValue);
    }

    public static boolean isBlankOrNullString(String value) {
        return ObjectUtils.isEmpty(value) || value.trim().isEmpty() || "".equalsIgnoreCase(value);
    }

    public static String buildMultiKey(Object... parts) {
        return Arrays.stream(parts)
                .map(s -> ObjectUtils.isEmpty(s) ? "NULL" : s.toString())
                .collect(Collectors.joining(ApplicationConstants.Symbol.HASHTAG.getValue()));
    }

    public static String buildKey(
            Object lot,
            Object unit,
            Object item,
            Object site,
            Object warehouse,
            Object location
    ) {
        if (ObjectUtils.isNotEmpty(location) && !Objects.equals(warehouse, location)) {
            return buildKeyWithOptionalLocation(lot, unit, item, site, warehouse, location);
        }
        return buildKeyWithOptionalLocation(lot, unit, item, site, warehouse);
    }

    public static String buildKey(
            Object unit,
            Object item,
            Object site,
            Object warehouse,
            Object location
    ) {
        if (ObjectUtils.isNotEmpty(location) && !Objects.equals(warehouse, location)) {
            return buildKeyWithOptionalLocation(unit, item, site, warehouse, location);
        }
        return buildKeyWithOptionalLocation(unit, item, site, warehouse);
    }

    public static String buildKey(
            Object item,
            Object site,
            Object warehouse,
            Object location
    ) {
        if (ObjectUtils.isNotEmpty(location) && !Objects.equals(warehouse, location)) {
            return buildKeyWithOptionalLocation(item, site, warehouse, location);
        }
        return buildKeyWithOptionalLocation(item, site, warehouse);
    }

    private static String buildKeyWithOptionalLocation(Object... baseKeys) {
        return StringUtils.buildMultiKey(baseKeys);
    }

}
