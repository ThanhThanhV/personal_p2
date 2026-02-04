package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.AttributeConditionDTO;
import com.xdp.inv.dto.request.AttributeConditionRequest;
import com.xdp.inv.dto.search.ItemSearch;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.ObjectUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.Operator;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemCustomRepo extends AbstractSqlProvider {

    static final String DEFAULT_STRING = "#";
    static final Long DEFAULT_LONG = -1L;

    final NamedParameterJdbcTemplate jdbcTemplate;

    public String getName() {
        return ItemCustomRepo.class.getSimpleName();
    }

    @Override
    public StringBuilder getInsertSql() {
        return null;
    }

    @Override
    public StringBuilder getUpdateSql() {
        return null;
    }

    @Override
    public StringBuilder getDeleteSql() {
        String sql = "DELETE FROM {db_schema}.item WHERE company_id = ? AND id = ?";
        return new StringBuilder(sql.replace("{db_schema}", getDBSchema()));
    }

    @Override
    public StringBuilder getDeleteOtherSql() {
        return null;
    }

    public Page<ItemDTO> search(
            RequestContext context,
            ItemSearch search,
            Pageable pageable
    ) {
        StringBuilder sql = new StringBuilder();
        MapSqlParameterSource params = new MapSqlParameterSource();

        sql.append(withSchema("""
                    SELECT DISTINCT
                        it.id,
                        it.code,
                        it.sku,
                        it.name,
                        it.unit,
                        it.goods_type_id,
                        it.goods_group_id,
                        it.goods_origin_id,
                        it.pricing_method,
                        it.standard_cost,
                        it.status,
                        it.create_date
                    FROM {{schema}}.item it
                    LEFT JOIN {{schema}}.category cg
                           ON cg.id = it.goods_group_id
                          AND cg.type = 'goods-group'
                    WHERE it.company_id = :cid
                """));

        params.addValue("cid", context.getCompanyId());

        buildBaseCondition(sql, params, search);
        buildAccountCondition(sql, params, search);
        buildAttributeConditions(sql, params, search.getConditions());

        sql.append(" ORDER BY it.create_date DESC ");
        sql.append(" LIMIT :limit OFFSET :offset ");

        params.addValue("limit", pageable.getPageSize());
        params.addValue("offset", pageable.getOffset());

        List<ItemDTO> data = jdbcTemplate.query(sql.toString(), params, mapRow());

        long total = count(context, search);

        return new PageImpl<>(data, pageable, total);
    }

    private long count(RequestContext context, ItemSearch search) {
        StringBuilder sql = new StringBuilder();
        MapSqlParameterSource params = new MapSqlParameterSource();

        sql.append(withSchema("""
                    SELECT COUNT(DISTINCT it.id)
                    FROM {{schema}}.item it
                    LEFT JOIN {{schema}}.category cg
                           ON cg.id = it.goods_group_id
                          AND cg.type = 'GOODS_GROUP'
                    WHERE it.company_id = :cid
                """));

        params.addValue("cid", context.getCompanyId());

        buildBaseCondition(sql, params, search);
        buildAccountCondition(sql, params, search);
        buildAttributeConditions(sql, params, search.getConditions());

        return jdbcTemplate.queryForObject(sql.toString(), params, Long.class);
    }

    private void buildBaseCondition(
            StringBuilder sql,
            MapSqlParameterSource params,
            ItemSearch search
    ) {
        if (StringUtils.hasText(search.getKeyword()) && !"#".equals(search.getKeyword())) {
            sql.append("""
                        AND LOWER(it.code || it.name) LIKE :keyword
                    """);
            params.addValue("keyword", "%" + search.getKeyword().toLowerCase() + "%");
        }

        if (search.getStatus() != null && search.getStatus() != -1) {
            sql.append(" AND it.status = :status ");
            params.addValue("status", search.getStatus());
        }

        // Loai hang hoa
        if (ObjectUtils.isNotEmpty(search.getGoodsTypeIds()) && !search.getGoodsTypeIds().contains(DEFAULT_LONG)) {
            sql.append(" AND it.goods_type_id IN (:goodsTypeIds) ");
            params.addValue("goodsTypeIds", search.getGoodsTypeIds());
        }

        // Nhom hang hoa
        if (ObjectUtils.isNotEmpty(search.getGoodsGroupIds()) && !search.getGoodsGroupIds().contains(DEFAULT_LONG)) {
            sql.append(" AND it.goods_group_id IN (:goodsGroupIds) ");
            params.addValue("goodsGroupIds", search.getGoodsGroupIds());
        }

        // Nguon goc hang hoa
        if (ObjectUtils.isNotEmpty(search.getGoodsOriginIds()) && !search.getGoodsOriginIds().contains(DEFAULT_LONG)) {
            sql.append(" AND it.goods_origin_id IN (:goodsOriginIds) ");
            params.addValue("goodsOriginIds", search.getGoodsOriginIds());
        }

        // Phuong thuc thanh toan
        if (ObjectUtils.isNotEmpty(search.getPricingMethods()) && !search.getPricingMethods().contains(DEFAULT_STRING)) {
            sql.append(" AND it.pricing_method IN (:pricingMethods) ");
            params.addValue("pricingMethods", search.getPricingMethods());
        }

        // Don vi tinh
        if (ObjectUtils.isNotEmpty(search.getUnits()) && !search.getUnits().contains(DEFAULT_STRING)) {
            sql.append(" AND it.unit IN (:units) ");
            params.addValue("units", search.getUnits());
        }
    }

    private List<AttributeConditionDTO> normalizeConditions(
            List<AttributeConditionRequest> raw
    ) {
        if (ObjectUtils.isEmpty(raw)) return List.of();

        List<AttributeConditionDTO> result = new ArrayList<>();

        for (AttributeConditionRequest r : raw) {
            // Khong co Default Value ---> Bo qua
            if (isEmptyDefaultValue(r.getDefaultValue())) {
                continue;
            }

            if (ObjectUtils.isEmpty(r.getOperators())) continue;

            List<Object> values = normalizeValues(r.getDefaultValue());

            if (ObjectUtils.isEmpty(values)) continue;

            // Multi = true
            if (Boolean.TRUE.equals(r.getMulti())) {
                if (values.size() != r.getOperators().size()) {
                    log.warn("---> Skip attribute {}: operators & values mismatch", r.getCode());
                    continue;
                }

                for (int i = 0; i < r.getOperators().size(); i++) {
                    result.add(buildCondition(
                            r,
                            r.getOperators().get(i),
                            List.of(values.get(i))
                    ));
                }
            }

            // Multi = false
            else {
                for (String op : r.getOperators()) {
                    Operator resolved = Operator.from(op);

                    if (resolved == Operator.IN) {
                        result.add(buildCondition(r, op, values));
                    } else if (resolved == Operator.BETWEEN) {
                        if (values.size() < 2) {
                            log.warn("Skip BETWEEN attribute {}: not enough values", r.getCode());
                            continue;
                        }
                        result.add(buildCondition(
                                r, op, values.subList(0, 2)
                        ));
                    } else {
                        result.add(buildCondition(
                                r, op, List.of(values.getFirst())
                        ));
                    }
                }
            }
        }

        return result;
    }

    private void buildAccountCondition(
            StringBuilder sql,
            MapSqlParameterSource params,
            ItemSearch search
    ) {
        if (ObjectUtils.isEmpty(search.getAccountIds()) || search.getAccountIds().contains(DEFAULT_STRING)) {
            return;
        }

        sql.append("""
                    AND (
                        it.account_id IN (:accountIds)
                        OR it.revenue_account IN (:accountIds)
                        OR it.cogs_account IN (:accountIds)
                        OR cg.account_id IN (:accountIds)
                        OR cg.revenue_account IN (:accountIds)
                        OR cg.cogs_account IN (:accountIds)
                    )
                """);

        params.addValue("accountIds", search.getAccountIds());
    }

    private void buildAttributeConditions(
            StringBuilder sql,
            MapSqlParameterSource params,
            List<AttributeConditionRequest> rawConditions
    ) {
        List<AttributeConditionDTO> conditions = normalizeConditions(rawConditions);
        if (ObjectUtils.isEmpty(conditions)) return;

        Map<String, List<AttributeConditionDTO>> grouped =
                conditions.stream()
                        .collect(Collectors.groupingBy(AttributeConditionDTO::getCode));

        int idx = 0;

        for (Map.Entry<String, List<AttributeConditionDTO>> entry : grouped.entrySet()) {
            sql.append(" AND ( ");

            List<String> orParts = new ArrayList<>();

            for (AttributeConditionDTO c : entry.getValue()) {
                orParts.add(buildJsonbCondition(c, params, idx++));
            }

            sql.append(String.join(" OR ", orParts));
            sql.append(" ) ");
        }
    }

    private String buildNumberValueCondition(
            AttributeConditionDTO c,
            String valExpr,
            MapSqlParameterSource params,
            int idx
    ) {
        Operator op = c.getResolvedOperator();
        String baseExpr = "(" + valExpr + ")::numeric";
        String param = "num_" + idx;

        return switch (op) {
            case EQ -> {
                params.addValue(param, c.getDefaultValue().getFirst());
                yield baseExpr + " = :" + param;
            }
            case NE -> {
                params.addValue(param, c.getDefaultValue().getFirst());
                yield baseExpr + " != :" + param;
            }
            case GT -> {
                params.addValue(param, c.getDefaultValue().getFirst());
                yield baseExpr + " > :" + param;
            }
            case GTE -> {
                params.addValue(param, c.getDefaultValue().getFirst());
                yield baseExpr + " >= :" + param;
            }
            case LT -> {
                params.addValue(param, c.getDefaultValue().getFirst());
                yield baseExpr + " < :" + param;
            }
            case LTE -> {
                params.addValue(param, c.getDefaultValue().getFirst());
                yield baseExpr + " <= :" + param;
            }
            case IN -> {
                params.addValue(param, c.getDefaultValue());
                yield baseExpr + " IN (:" + param + ")";
            }
            default -> throw new IllegalStateException(
                    "---> Unexpected operator for NUMBER: " + op
            );
        };
    }

    private String buildStringValueCondition(
            AttributeConditionDTO c,
            String valExpr,
            MapSqlParameterSource params,
            int idx
    ) {
        Operator op = c.getResolvedOperator();
        String param = "str_" + idx;

        return switch (op) {
            case EQ -> {
                params.addValue(param, c.getDefaultValue().getFirst());
                yield valExpr + " = :" + param;
            }
            case NE -> {
                params.addValue(param, c.getDefaultValue().getFirst());
                yield valExpr + " != :" + param;
            }
            case IN -> {
                params.addValue(param, c.getDefaultValue());
                yield valExpr + " IN (:" + param + ")";
            }
            default -> throw new IllegalStateException(
                    "---> Unexpected operator for STRING: " + op
            );
        };
    }

    private String buildDateValueCondition(
            AttributeConditionDTO c,
            String valExpr,
            MapSqlParameterSource params,
            int idx
    ) {
        Operator op = c.getResolvedOperator();
        String baseExpr = "(" + valExpr + ")::date";

        return switch (op) {
            case EQ -> {
                String p = "date_" + idx;
                params.addValue(
                        p,
                        LocalDate.parse(c.getDefaultValue().getFirst().toString())
                );
                yield baseExpr + " = :" + p;
            }
            case BETWEEN -> {
                String from = "from_" + idx;
                String to = "to_" + idx;

                params.addValue(
                        from,
                        LocalDate.parse(c.getDefaultValue().get(0).toString())
                );
                params.addValue(
                        to,
                        LocalDate.parse(c.getDefaultValue().get(1).toString())
                );

                yield baseExpr + " BETWEEN :" + from + " AND :" + to;
            }
            default -> throw new IllegalStateException(
                    "---> Unexpected operator for DATE: " + op
            );
        };
    }

    private String buildJsonbCondition(
            AttributeConditionDTO c,
            MapSqlParameterSource params,
            int idx
    ) {
        String alias = "ia" + idx;
        String codeParam = "code_" + idx;

        params.addValue(codeParam, c.getCode());

        // NOTE:
        // values là jsonb array → hiện tại so sánh phần tử đầu
        String valueExpr = alias + ".values->>0";

        String valueCondition = switch (c.getDataType()) {
            case NUMBER -> buildNumberValueCondition(c, valueExpr, params, idx);
            case STRING -> buildStringValueCondition(c, valueExpr, params, idx);
            case DATE -> buildDateValueCondition(c, valueExpr, params, idx);
            default -> throw new IllegalArgumentException(
                    "---> Unsupported AttributeDataType: " + c.getDataType()
            );
        };

        return withSchema("""
                    EXISTS (
                        SELECT 1
                        FROM {{schema}}.item_attribute %s
                        WHERE %s.item_id = it.id
                          AND %s.code = :%s
                          AND %s
                    )
                """.formatted(alias, alias, alias, codeParam, valueCondition));
    }

    private RowMapper<ItemDTO> mapRow() {
        return (rs, rowNum) -> {
            ItemDTO dto = new ItemDTO();

            dto.setId(rs.getLong("id"));
            dto.setCode(rs.getString("code"));
            dto.setSku(rs.getString("sku"));
            dto.setName(rs.getString("name"));
            dto.setUnit(rs.getString("unit"));

            dto.setGoodsTypeId(rs.getLong("goods_type_id"));
            dto.setGoodsGroupId(rs.getLong("goods_group_id"));
            dto.setGoodsOriginId(rs.getLong("goods_origin_id"));

            dto.setPricingMethod(rs.getString("pricing_method"));
            dto.setStandardCost(rs.getDouble("standard_cost"));

            dto.setStatus(rs.getInt("status"));
            dto.setCreateDate(rs.getTimestamp("create_date"));

            return dto;
        };
    }

    private List<Object> normalizeValues(Object raw) {
        if (raw == null) return List.of();

        if (raw instanceof List<?> list) {
            return new ArrayList<>(list);
        }

        return List.of(raw);
    }

    private AttributeConditionDTO buildCondition(
            AttributeConditionRequest r,
            String operator,
            List<Object> values
    ) {
        return AttributeConditionDTO.builder()
                .code(r.getCode())
                .dataType(r.getDataType())
                .operator(operator)
                .defaultValue(values)
                .build();
    }

    private boolean isEmptyDefaultValue(Object value) {
        if (value == null) return true;

        if (value instanceof String s) {
            return !StringUtils.hasText(s);
        }

        if (value instanceof Collection<?> c) {
            return c.isEmpty();
        }

        return false;
    }

}
