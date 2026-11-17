package com.xdp.scm_inv.sdk.dto.condition;

import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

@Component
@Slf4j
// Contract/SQL danh mục cũ; caller mới dùng DTO điều kiện và API tìm kiếm tại MD.
@Deprecated(forRemoval = true)
public class ConditionSqlBuilder {

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    private static final Pattern NUMBER_PATTERN = Pattern.compile("^-?\\d+(\\.\\d+)?$");

    // private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE;

    // private static final Pattern ISO_DATE_PATTERN = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private static final List<DateTimeFormatter> DATE_FORMATTERS = List.of(
            DateTimeFormatter.ISO_LOCAL_DATE,                // 2024-01-01
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),       // 01/01/2024
            DateTimeFormatter.ofPattern("dd-MM-yyyy"),       // 01-01-2024
            DateTimeFormatter.ofPattern("yyyy/MM/dd"),       // 2024/01/01
            DateTimeFormatter.ISO_DATE_TIME                  // 2024-01-01T10:20:30
    );

    public void appendConditions(
            StringBuilder sql,
            MapSqlParameterSource params,
            ConditionTreeDTO tree,
            ConditionConstants.Scope scope,
            String rootAlias
    ) {
        if (tree == null || ObjectUtils.isEmpty(tree.getGroups())) return;

        sql.append(" AND ( ");

        List<String> groupSql = new ArrayList<>();
        int idx = 0;

        for (ConditionGroupDTO group : tree.getGroups()) {
            if (ObjectUtils.isEmpty(group.getConditions())) continue;

            List<String> condSql = new ArrayList<>();
            for (ConditionLeafDTO leaf : group.getConditions()) {
                condSql.add(buildLeafCondition(leaf, params, idx++, scope, rootAlias));
            }

            String groupLogic = normalizeLogic(group.getLogic(), tree.getLogic());
            groupSql.add("(" + String.join(" " + groupLogic + " ", condSql) + ")");
        }

        sql.append(String.join(
                " " + normalizeLogic(tree.getLogic()) + " ",
                groupSql
        ));

        sql.append(" ) ");
    }

    private String buildLeafCondition(
            ConditionLeafDTO leaf,
            MapSqlParameterSource params,
            int idx,
            ConditionConstants.Scope scope,
            String rootAlias
    ) {
        String alias = "v" + idx;
        String codeParam = "code_" + idx;

        params.addValue(codeParam, leaf.getCode());

        ConditionDTO dto = ConditionDTO.builder()
                .code(leaf.getCode())
                .operator(leaf.getOperator())
                .defaultValue(leaf.getValues())
                .dataType(detectDataType(leaf.getValues()))
                .build();

        // v.val la tung phan tu trong jsonb array
        String valueExpr = "v.val";

        String valueCondition = buildValueCondition(dto, valueExpr, params, idx);

        return wrapExists(scope, alias, codeParam, valueCondition, rootAlias);
    }

    private String wrapExists(
            ConditionConstants.Scope scope,
            String alias,
            String codeParam,
            String valueCondition,
            String rootAlias
    ) {
        return """
                EXISTS (
                    SELECT 1
                    FROM %s.%s %s
                    JOIN LATERAL jsonb_array_elements_text(%s.values) v(val) ON TRUE
                    WHERE %s.%s = %s.id
                      AND %s.code = :%s
                      AND %s
                )
                """.formatted(
                dbSchema,
                scope.table,
                alias,
                alias,
                alias,
                scope.fk,
                rootAlias,
                alias,
                codeParam,
                valueCondition
        );
    }

    private String buildNumber(
            ConditionDTO c,
            String valExpr,
            MapSqlParameterSource params,
            int idx
    ) {
        ConditionConstants.Operator op = c.getResolvedOperator();
        List<Object> values = c.getDefaultValue();

        // SAFE CAST: chi cast khi value la number, neu khong thi tra ve null (ko match)
        String safeNumeric = """
                    CASE
                        WHEN %s ~ '^-?\\d+(\\.\\d+)?$'
                        THEN (%s)::numeric
                    END
                """.formatted(valExpr, valExpr);

        // Loai bo value khong phai la so tu FE
        List<BigDecimal> parsedValues = values.stream()
                .map(v -> {
                    try {
                        return new BigDecimal(v.toString());
                    } catch (Exception e) {
                        return null;
                    }
                })
                .filter(Objects::nonNull)
                .toList();

        if (parsedValues.isEmpty()) {
            // Neu khong co value nao la number hop le, thi tra ve dieu kien sai (ko match)
            return "1=0";
        }

        if (op == ConditionConstants.Operator.IN || (op == ConditionConstants.Operator.EQ && parsedValues.size() > 1)) {
            String p = "num_" + idx;
            params.addValue(p, parsedValues);
            return safeNumeric + " IN (:" + p + ")";
        }

        return buildMultiValue(safeNumeric, op, parsedValues, "num_" + idx, params);
    }

    private String buildString(
            ConditionDTO c,
            String valExpr,
            MapSqlParameterSource params,
            int idx
    ) {
        ConditionConstants.Operator op = c.getResolvedOperator();
        String expr = "LOWER(" + valExpr + ")";
        List<String> values = c.getDefaultValue()
                .stream()
                .map(v -> v.toString().toLowerCase())
                .toList();

        if (op == ConditionConstants.Operator.IN) {
            params.addValue("str_" + idx, values);
            return expr + " IN (:str_" + idx + ")";
        }

        return buildMultiValue(expr, op, values, "str_" + idx, params);
    }

    private String buildDate(
            ConditionDTO c,
            String valExpr,
            MapSqlParameterSource params,
            int idx
    ) {
        ConditionConstants.Operator op = c.getResolvedOperator();
        String base = "(" + valExpr + ")::date";
        List<Object> values = c.getDefaultValue();

        if (op == ConditionConstants.Operator.BETWEEN) {
            if (values.size() != 2) {
                throw new IllegalArgumentException("BETWEEN requires exactly 2 values");
            }

            String f = "from_" + idx;
            String t = "to_" + idx;

            params.addValue(f, LocalDate.parse(values.get(0).toString()));
            params.addValue(t, LocalDate.parse(values.get(1).toString()));

            return base + " BETWEEN :" + f + " AND :" + t;
        }

        List<LocalDate> parsed = values.stream()
                .map(v -> LocalDate.parse(v.toString()))
                .toList();

        return buildMultiValue(base, op, parsed, "date_" + idx, params);
    }

    private String buildBoolean(
            ConditionDTO c,
            String valExpr,
            MapSqlParameterSource params,
            int idx
    ) {
        String p = "bool_" + idx;
        params.addValue(p, Boolean.parseBoolean(c.getDefaultValue().getFirst().toString()));
        return "(" + valExpr + ")::boolean = :" + p;
    }

    private String buildMultiValue(
            String baseExpr,
            ConditionConstants.Operator op,
            List<?> values,
            String paramPrefix,
            MapSqlParameterSource params
    ) {
        if (values.size() == 1) {
            params.addValue(paramPrefix, values.getFirst());
            return baseExpr + " " + op.sql() + " :" + paramPrefix;
        }

        List<String> parts = new ArrayList<>();
        for (int i = 0; i < values.size(); i++) {
            String p = paramPrefix + "_" + i;
            params.addValue(p, values.get(i));
            parts.add(baseExpr + " " + op.sql() + " :" + p);
        }

        return "(" + String.join(" OR ", parts) + ")";
    }

    private String buildValueCondition(
            ConditionDTO dto,
            String valueExpr,
            MapSqlParameterSource params,
            int idx
    ) {
        return switch (dto.getDataType()) {
            case NUMBER -> buildNumber(dto, valueExpr, params, idx);
            case STRING, ENUM -> buildString(dto, valueExpr, params, idx);
            case DATE -> buildDate(dto, valueExpr, params, idx);
            case BOOLEAN -> buildBoolean(dto, valueExpr, params, idx);
        };
    }

    private ConditionConstants.DataType detectDataType(List<Object> values) {
        if (ObjectUtils.isEmpty(values)) {
            return ConditionConstants.DataType.STRING;
        }

        boolean allNumber = true;
        boolean allDate = true;

        for (Object v : values) {
            if (v == null) continue;

            String s = v.toString().trim();

            // Number
            if (!NUMBER_PATTERN.matcher(s).matches()) {
                allNumber = false;
            }

            // Instant
            if (!isValidDate(s)) {
                allDate = false;
            }

            if (!allNumber && !allDate) {
                return ConditionConstants.DataType.STRING;
            }
        }

        if (allNumber) return ConditionConstants.DataType.NUMBER;
        return ConditionConstants.DataType.DATE;
    }

    private boolean isValidDate(String s) {
        for (DateTimeFormatter formatter : DATE_FORMATTERS) {
            try {
                formatter.parse(s);
                return true;
            } catch (DateTimeParseException ignored) {
            }
        }
        return false;
    }

    private String normalizeLogic(String... candidates) {
        for (String logic : candidates) {
            if (StringUtils.hasText(logic)) {
                String normalized = logic.trim().toUpperCase();
                if (!normalized.equals("AND") && !normalized.equals("OR")) {
                    throw new IllegalArgumentException("---> Invalid logic: " + logic);
                }
                return normalized;
            }
        }
        return "AND";
    }

}
