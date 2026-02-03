package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.AttributeConditionDTO;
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
import java.util.List;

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

        sql.append("""
                    SELECT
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
                    FROM %s.item it
                    WHERE it.company_id = :cid
                """.formatted(getDBSchema()));

        params.addValue("cid", context.getCompanyId());

        buildBaseCondition(sql, params, search);
        buildAttributeConditions(sql, params, search.getAttributeConditions());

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

        sql.append("""
                    SELECT COUNT(DISTINCT it.id)
                    FROM %s.item it
                    WHERE it.company_id = :cid
                """.formatted(getDBSchema()));

        params.addValue("cid", context.getCompanyId());

        buildBaseCondition(sql, params, search);
        buildAttributeConditions(sql, params, search.getAttributeConditions());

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

    private void buildAttributeConditions(
            StringBuilder sql,
            MapSqlParameterSource params,
            List<AttributeConditionDTO> conditions
    ) {
        if (ObjectUtils.isEmpty(conditions)) return;

        int idx = 0;
        for (AttributeConditionDTO cond : conditions) {
            String expr = buildJsonbCondition(cond, params, idx++);
            sql.append(" AND ").append(expr);
        }
    }

    private String buildNumberValueCondition(
            AttributeConditionDTO c,
            String valExpr,
            MapSqlParameterSource params,
            int idx
    ) {
        String param = "num_" + idx;
        params.addValue(param, c.getValues().getFirst());

        return switch (c.getOperator()) {
            case GT -> valExpr + "::numeric > :" + param;
            case GTE -> valExpr + "::numeric >= :" + param;
            case LT -> valExpr + "::numeric < :" + param;
            case LTE -> valExpr + "::numeric <= :" + param;
            case EQ -> valExpr + "::numeric = :" + param;
            case IN -> {
                params.addValue(param, c.getValues());
                yield valExpr + "::numeric IN (:" + param + ")";
            }
            default -> throw new IllegalArgumentException("NUMBER operator not supported");
        };
    }

    private String buildStringValueCondition(
            AttributeConditionDTO c,
            String valExpr,
            MapSqlParameterSource params,
            int idx
    ) {
        String param = "str_" + idx;

        return switch (c.getOperator()) {
            case EQ -> {
                params.addValue(param, c.getValues().getFirst());
                yield valExpr + " = :" + param;
            }
            case LIKE -> {
                params.addValue(param, "%" + c.getValues().getFirst() + "%");
                yield valExpr + " ILIKE :" + param;
            }
            case IN -> {
                params.addValue(param, c.getValues());
                yield valExpr + " IN (:" + param + ")";
            }
            default -> throw new IllegalArgumentException("STRING operator not supported");
        };
    }

    private String buildDateValueCondition(
            AttributeConditionDTO c,
            String valExpr,
            MapSqlParameterSource params,
            int idx
    ) {
        return switch (c.getOperator()) {
            case EQ -> {
                String p = "date_" + idx;
                params.addValue(p, LocalDate.parse(c.getValues().getFirst().toString()));
                yield "(" + valExpr + ")::date = :" + p;
            }
            case BETWEEN -> {
                String from = "from_" + idx;
                String to = "to_" + idx;
                params.addValue(from, LocalDate.parse(c.getValues().get(0).toString()));
                params.addValue(to, LocalDate.parse(c.getValues().get(1).toString()));
                yield "(" + valExpr + ")::date BETWEEN :" + from + " AND :" + to;
            }
            default -> throw new IllegalArgumentException("DATE operator not supported");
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

        String valueExpr = alias + ".values->>0";

        String valueCondition = switch (c.getDataType()) {
            case NUMBER -> buildNumberValueCondition(c, valueExpr, params, idx);
            case STRING -> buildStringValueCondition(c, valueExpr, params, idx);
            case BOOLEAN -> null;
            case DATE -> buildDateValueCondition(c, valueExpr, params, idx);
            case ENUM -> null;
        };

        return """
                EXISTS (
                    SELECT 1
                    FROM scm_inv_service.item_attribute %s
                    WHERE %s.item_id = it.id
                      AND %s.code = :%s
                      AND %s
                )
                """.formatted(alias, alias, alias, codeParam, valueCondition);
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

}
