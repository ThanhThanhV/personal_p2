package com.xdp.inv.repository.custom;

import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.condition.ConditionConstants.Scope;
import com.xdp.scm_inv.sdk.dto.condition.ConditionSqlBuilder;
import com.xdp.scm_inv.sdk.dto.search.ItemSearch;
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

import java.sql.Timestamp;
import java.util.List;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public class ItemCustomRepo extends AbstractSqlProvider {

    static final String DEFAULT_STRING = "#";
    static final Long DEFAULT_LONG = -1L;

    final NamedParameterJdbcTemplate jdbcTemplate;

    private final ConditionSqlBuilder conditionSqlBuilder;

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
                        COALESCE(it.lot_managed, FALSE) AS lot_managed,
                        COALESCE(it.use_manual_lot, FALSE) AS use_manual_lot,
                        COALESCE(it.serial_required, FALSE) AS serial_required,
                        COALESCE(it.serial_supplier_required, FALSE) AS serial_supplier_required,
                        it.expiry_managed,
                        it.expiry_calculation_method,
                        it.expiry_days,
                        it.expiry_policy_version,
                        it.standard_cost,
                        cgg.account_id,
                        it.status,
                        it.create_by,
                        it.create_date,
                        it.update_by,
                        it.modified_date,
                        it.vendor_id,
                        it.vendor_item_code,
                        it.item_name_xml,
                        it.org_id
                    FROM {{schema}}.item it
                    LEFT JOIN {{schema}}.category cgg
                           ON cgg.id = it.goods_group_id AND cgg.type = 'goods-group'
                    WHERE it.company_id = :cid
                """));

        params.addValue("cid", context.getCompanyId());

        buildBaseCondition(sql, params, search);
        buildAccountCondition(sql, params, search);

        conditionSqlBuilder.appendConditions(
                sql,
                params,
                search.getConditions(),
                Scope.ITEM,
                "it"
        );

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
                    LEFT JOIN {{schema}}.category cgg
                           ON cgg.id = it.goods_group_id AND cgg.type = 'goods-group'
                    WHERE it.company_id = :cid
                """));

        params.addValue("cid", context.getCompanyId());

        buildBaseCondition(sql, params, search);
        buildAccountCondition(sql, params, search);

        conditionSqlBuilder.appendConditions(
                sql,
                params,
                search.getConditions(),
                Scope.ITEM,
                "it"
        );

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
                        OR cgg.account_id IN (:accountIds)
                        OR cgg.revenue_account IN (:accountIds)
                        OR cgg.cogs_account IN (:accountIds)
                    )
                """);

        params.addValue("accountIds", search.getAccountIds());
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
            dto.setAccountId(rs.getString("account_id"));

            dto.setPricingMethod(rs.getString("pricing_method"));
            dto.setLotManaged(rs.getBoolean("lot_managed"));
            dto.setUseManualLot(rs.getBoolean("use_manual_lot"));
            dto.setSerialRequired(rs.getBoolean("serial_required"));
            dto.setSerialSupplierRequired(rs.getBoolean("serial_supplier_required"));
            dto.setExpiryManaged(rs.getBoolean("expiry_managed"));
            dto.setExpiryCalculationMethod(rs.getString("expiry_calculation_method"));
            dto.setExpiryDays(rs.getObject("expiry_days", Integer.class));
            dto.setExpiryPolicyVersion(rs.getLong("expiry_policy_version"));
            dto.setStandardCost(rs.getBigDecimal("standard_cost"));

            dto.setStatus(rs.getInt("status"));

            dto.setCreateBy(rs.getString("create_by"));

            Timestamp createDate = rs.getTimestamp("create_date");
            dto.setCreateDate(
                    createDate != null
                            ? createDate.toInstant()
                            : null
            );

            dto.setUpdateBy(rs.getString("update_by"));

            Timestamp modifiedDate = rs.getTimestamp("modified_date");
            dto.setModifiedDate(
                    modifiedDate != null
                            ? modifiedDate.toInstant()
                            : null
            );

            long vendorId = rs.getLong("vendor_id");
            dto.setVendorId(rs.wasNull() ? null : vendorId);
            dto.setVendorItemCode(rs.getString("vendor_item_code"));
            dto.setItemNameXML(rs.getString("item_name_xml"));

            long orgId = rs.getLong("org_id");
            dto.setOrgId(rs.wasNull() ? null : orgId);

            return dto;
        };
    }

}
