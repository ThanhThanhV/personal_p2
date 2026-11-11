package com.xdp.inv.utils;

import com.xdp.scm_inv.sdk.dto.condition.ConditionConstants.DataType;
import com.xdp.lib.exceptions.BusinessException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

// Chỉ giữ để CRUD thuộc tính legacy chạy tạm; validation danh mục mới thuộc MD.
@Deprecated(forRemoval = true)
public final class AttributeValueValidator {

    private AttributeValueValidator() {
    }

    public static void validate(
            DataType dataType,
            List<Object> values,
            String code
    ) {
        if (values == null) return;

        switch (dataType) {
            case STRING -> validateString(values, code);
            case NUMBER -> validateNumber(values, code);
            case BOOLEAN -> validateBoolean(values, code);
            case DATE -> validateDate(values, code);
            case ENUM -> validateEnum(values, code);
        }
    }

    private static void validateString(List<Object> values, String code) {
        for (Object v : values) {
            if (!(v instanceof String)) {
                throw error(code, "STRING", v);
            }
        }
    }

    private static void validateNumber(List<Object> values, String code) {
        for (Object v : values) {
            if (v instanceof Number) continue;

            if (v instanceof String s) {
                try {
                    new BigDecimal(s);
                    continue;
                } catch (Exception ignored) {
                }
            }
            throw error(code, "NUMBER", v);
        }
    }

    private static void validateBoolean(List<Object> values, String code) {
        for (Object v : values) {
            if (v instanceof Boolean) continue;

            if (v instanceof String s &&
                    ("true".equalsIgnoreCase(s) || "false".equalsIgnoreCase(s)))
                continue;

            throw error(code, "BOOLEAN", v);
        }
    }

    private static void validateDate(List<Object> values, String code) {
        for (Object v : values) {
            if (v instanceof LocalDate) continue;

            if (v instanceof String s) {
                try {
                    LocalDate.parse(s);
                    continue;
                } catch (Exception ignored) {
                }
            }
            throw error(code, "DATE yyyy-MM-dd", v);
        }
    }

    private static void validateEnum(List<Object> values, String code) {
        if (values.isEmpty())
            throw new BusinessException("ENUM_EMPTY",
                    "ENUM [%s] phải có giá trị".formatted(code));

        Set<String> unique = new HashSet<>();
        for (Object v : values) {
            if (!(v instanceof String))
                throw error(code, "ENUM STRING", v);

            if (!unique.add((String) v))
                throw new BusinessException("ENUM_DUP",
                        "ENUM [%s] bị trùng giá trị".formatted(code));
        }
    }

    private static BusinessException error(String code, String expect, Object actual) {
        return new BusinessException(
                "ATTRIBUTE_VALUE_INVALID",
                "Thuộc tính [%s] yêu cầu %s nhưng nhận %s"
                        .formatted(code, expect, actual)
        );
    }

}
