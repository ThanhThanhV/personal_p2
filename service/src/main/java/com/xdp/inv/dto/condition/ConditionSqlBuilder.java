package com.xdp.inv.dto.condition;

import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.AttributeScope;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.Operator;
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
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;

@Component
@Slf4j
public class ConditionSqlBuilder {

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    private static final DateTimeFormatter ISO_DATE =
            DateTimeFormatter.ISO_LOCAL_DATE;

    private static final Pattern ISO_DATE_PATTERN =
            Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    public void appendConditions(
            StringBuilder sql,
            MapSqlParameterSource params,
            ConditionTreeDTO tree,
            ApplicationConstants.AttributeScope scope,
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

            String groupLogic = normalizeLogic(
                    group.getLogic(),
                    tree.getLogic()
            );

            groupSql.add(
                    "(" + String.join(" " + groupLogic + " ", condSql) + ")"
            );
        }

        String treeLogic = normalizeLogic(tree.getLogic());

        sql.append(String.join(
                " " + treeLogic + " ",
                groupSql
        ));

        sql.append(" ) ");
    }

    private String buildLeafCondition(
            ConditionLeafDTO leaf,
            MapSqlParameterSource params,
            int idx,
            AttributeScope scope,
            String rootAlias
    ) {
        String alias = "zimji" + idx;
        String codeParam = "code_" + idx;

        params.addValue(codeParam, leaf.getCode());

        String valueExpr = alias + ".values->>0";

        ConditionDTO dto = ConditionDTO.builder()
                .code(leaf.getCode())
                .operator(leaf.getOperator())
                .defaultValue(leaf.getValues())
                .dataType(detectDataType(leaf.getValues()))
                .build();

        String valueCondition = buildValueCondition(dto, valueExpr, params, idx);

        return wrapExists(scope, alias, codeParam, valueCondition, rootAlias);
    }

    private String wrapExists(
            AttributeScope scope,
            String alias,
            String codeParam,
            String valueCondition,
            String rootAlias
    ) {
        return """
                EXISTS (
                    SELECT 1
                    FROM %s.%s %s
                    WHERE %s.%s = %s.id
                      AND %s.code = :%s
                      AND %s
                )
                """.formatted(
                dbSchema,
                scope.table,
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
        Operator op = c.getResolvedOperator();
        String base = "(" + valExpr + ")::numeric";
        List<Object> values = c.getDefaultValue();

        // EQ + nhiều value → IN
        if (op == Operator.EQ && values.size() > 1) {
            String p = "num_" + idx;
            params.addValue(p, values);
            return base + " IN (:" + p + ")";
        }

        if (op == Operator.IN) {
            String p = "num_" + idx;
            params.addValue(p, values);
            return base + " IN (:" + p + ")";
        }

        return buildMultiValue(base, op, values, "num_" + idx, params);
    }

    private String buildString(
            ConditionDTO c,
            String valExpr,
            MapSqlParameterSource params,
            int idx
    ) {
        Operator op = c.getResolvedOperator();
        String expr = "LOWER(" + valExpr + ")";
        List<Object> values = c.getDefaultValue();

        if (op == Operator.IN) {
            params.addValue(
                    "str_" + idx,
                    values.stream().map(v -> v.toString().toLowerCase()).toList()
            );
            return expr + " IN (:str_" + idx + ")";
        }

        return buildMultiValue(
                expr,
                op,
                values.stream().map(v -> v.toString().toLowerCase()).toList(),
                "str_" + idx,
                params
        );
    }

    private String buildDate(
            ConditionDTO c,
            String valExpr,
            MapSqlParameterSource params,
            int idx
    ) {
        Operator op = c.getResolvedOperator();
        String base = "(" + valExpr + ")::date";
        List<Object> values = c.getDefaultValue();

        if (op == Operator.BETWEEN) {
            if (values.size() != 2) {
                throw new IllegalArgumentException("BETWEEN requires exactly 2 values");
            }

            String f = "from_" + idx;
            String t = "to_" + idx;
            params.addValue(f, LocalDate.parse(values.get(0).toString()));
            params.addValue(t, LocalDate.parse(values.get(1).toString()));
            return base + " BETWEEN :" + f + " AND :" + t;
        }

        List<Object> parsed = Collections.singletonList(values.stream()
                .map(v -> LocalDate.parse(v.toString()))
                .toList());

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
            Operator op,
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

    private ApplicationConstants.AttributeDataType detectDataType(List<Object> values) {
        if (ObjectUtils.isEmpty(values)) {
            return ApplicationConstants.AttributeDataType.STRING;
        }

        boolean allNumber = true;
        boolean allDate = true;

        for (Object v : values) {
            if (v == null) continue;

            String s = v.toString().trim();

            // NUMBER
            try {
                new BigDecimal(s);
            } catch (Exception e) {
                allNumber = false;
            }

            // DATE yyyy-MM-dd
            if (!ISO_DATE_PATTERN.matcher(s).matches()) {
                allDate = false;
            } else {
                try {
                    LocalDate.parse(s, ISO_DATE);
                } catch (DateTimeParseException e) {
                    allDate = false;
                }
            }
        }

        if (allNumber) return ApplicationConstants.AttributeDataType.NUMBER;
        if (allDate) return ApplicationConstants.AttributeDataType.DATE;
        return ApplicationConstants.AttributeDataType.STRING;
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
