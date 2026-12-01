package com.xdp.inv.utils;

import com.fasterxml.jackson.core.type.TypeReference;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.lib.utils.Constants;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.apache.commons.lang3.ObjectUtils;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

public class MapUtils extends com.xdp.lib.utils.MapUtils {

    /** Không có mã thì giữ bộ lọc ID; có cả hai thì lấy giao, không sửa tập của caller/lookup. */
    public static Set<Long> resolveIds(Set<Long> ids, Set<String> codes, Supplier<Set<Long>> lookup) {
        if (ObjectUtils.isEmpty(codes)) {
            return ids;
        }
        Set<Long> result = new HashSet<>(lookup.get());
        if (ObjectUtils.isNotEmpty(ids)) {
            result.retainAll(ids);
        }
        return result;
    }

    /** Cộng các giá trị có mặt; hai giá trị null vẫn giữ null, không tự thay thành 0. */
    public static BigDecimal addNullable(BigDecimal previous, BigDecimal value) {
        return value == null ? previous : (previous == null ? value : previous.add(value));
    }

    /** Resolve by business code first; use the persistence ID only when code has no match. */
    public static <T> T resolve(
            String code,
            Long id,
            Map<String, T> byCode,
            Map<Long, T> byId
    ) {
        T result = code != null && !code.isBlank() && byCode != null
                ? byCode.get(code)
                : null;
        return result != null || byId == null ? result : byId.get(id);
    }

    /** Add non-null values and ignore blank strings when collecting reference keys. */
    public static <T> void add(T value, Set<T> values) {
        if (values != null
                && value != null
                && (!(value instanceof String text) || !text.isBlank())) {
            values.add(value);
        }
    }

    public static BigDecimal safe(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    @SuppressWarnings("unchecked")
    public static <T> T getField(Object obj, String fieldName) {
        if (obj == null) return null;

        Class<?> clazz = obj.getClass();

        while (clazz != null && clazz != Object.class) {
            try {
                Field f = clazz.getDeclaredField(fieldName);
                f.setAccessible(true);
                return (T) f.get(obj);
            } catch (NoSuchFieldException ignored) {
                clazz = clazz.getSuperclass();
            } catch (IllegalAccessException e) {
                throw new RuntimeException("Cannot access field: " + fieldName, e);
            }
        }
        return null;
    }

    public static List<Map<String, Object>> getListMap(Map<String, Object> map, String key) {
        List<Map<String, Object>> result = new ArrayList<>();
        if (map != null) {
            if (map.containsKey(key)) {
                Object value = map.get(key);
                if (value instanceof List) {
                    return (List<Map<String, Object>>) value;
                }
            }
        }
        return result;
    }

    public static String replace(Map<String, Object> mapper, String temp) {
        StringBuilder buffer = new StringBuilder();
        if (temp != null && !temp.isEmpty()) {
            Matcher matcher = Constants.PATTERN_URI.matcher(temp);
            int count = 0;
            while (matcher.find()) {
                String name = matcher.group("name");
                if (mapper != null && mapper.containsKey(name)) {
                    Object value = mapper.get(name);
                    if (value == null) {
                        value = "";
                    }
                    matcher.appendReplacement(buffer, value.toString());
                } else {
                    matcher.appendReplacement(buffer, "N/A");
                }
                count++;
                if (count > 1000) {
                    break;
                }
            }
            matcher.appendTail(buffer);
        }
        return buffer.toString();
    }

    public static Map<String, Object> convertStringToMap(String str) {
        ObjectMapper objectMapper = new ObjectMapper();
        try {
            return objectMapper.readValue(str, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            e.printStackTrace();
        }
        return new HashMap<>();
    }

    private static final Pattern CAMEL_CASE_PATTERN = Pattern.compile("(?=\\p{Upper})");

    public static Map<String, Object> processMapperData(
            Map<String, Object> data
    ) {
        Map<String, Object> result = new HashMap<>();

        data.forEach((key, value) -> {
            String column = CAMEL_CASE_PATTERN
                    .splitAsStream(key)
                    .map(String::toLowerCase)
                    .collect(Collectors.joining("_"));

            result.put(column, value);
        });

        return result;
    }

}
