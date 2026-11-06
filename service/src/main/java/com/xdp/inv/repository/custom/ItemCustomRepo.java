package com.xdp.inv.repository.custom;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.lib.dto.RequestContext;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.ItemExchangeDTO;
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

import java.math.BigDecimal;
import java.math.BigInteger;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
@FieldDefaults(level = AccessLevel.PRIVATE)
// Danh mục do MD sở hữu; giữ query legacy cho đến khi hoàn tất chuyển luồng và báo cáo.
@Deprecated(forRemoval = true)
public class ItemCustomRepo extends AbstractSqlProvider {

    /** Chỉ các bảng thuộc aggregate Item; payload Kafka không được chọn bảng SQL tùy ý. */
    private static final List<String> SYNC_TABLES = List.of("item", "item_attribute", "item_exchange",
            "item_packaging", "item_exchange_history", "item_standard_cost_history", "item_expiry_policy_history");

    // Cột chung của từng entity; bỏ cột legacy vật lý thừa nhưng không bỏ thiếu cột nghiệp vụ đang hỗ trợ.
    private static final Map<String, Set<String>> SYNC_COLUMNS = Map.ofEntries(
            Map.entry("item", Set.of(
                    "account_id", "code", "company_id", "create_by", "create_date", "description",
                    "expiry_calculation_method", "expiry_days", "expiry_managed", "expiry_policy_version", "goods_group_id", "goods_origin_id",
                    "goods_property_id", "goods_type_id", "gross_weight", "id", "item_name_xml", "last_cost",
                    "lead_time", "lot_managed", "max_on_hand", "min_on_hand", "modified_date", "name",
                    "net_weight", "old_material_number", "org_id", "pricing_method", "safety_stock", "serial_required",
                    "serial_supplier_required", "shelf_life", "size", "sku", "standard_cost", "status",
                    "stock", "tag_type", "tags", "unit", "update_by", "use_manual_lot",
                    "vendor_id", "vendor_item_code", "version", "weight_unit")),
            Map.entry("item_attribute", Set.of(
                    "attribute_id", "code", "company_id", "create_by", "create_date", "data_type",
                    "id", "item_id", "modified_date", "name", "status", "update_by",
                    "values", "version")),
            Map.entry("item_exchange", Set.of(
                    "company_id", "create_by", "create_date", "from_unit", "id", "item_id",
                    "lock", "modified_date", "rate", "status", "to_unit", "update_by",
                    "version", "whole_quantity_only")),
            Map.entry("item_packaging", Set.of(
                    "barcode", "barcode_source", "barcode_type", "code", "company_id", "create_by",
                    "create_date", "default_picking", "default_receiving", "default_shipping", "dimension_uom", "gross_weight",
                    "height", "id", "item_id", "length", "modified_date", "net_weight",
                    "packaging_type", "status", "uom", "update_by", "version", "weight_uom",
                    "width")),
            Map.entry("item_exchange_history", Set.of(
                    "action", "change_source", "company_id", "create_by", "create_date", "from_unit",
                    "id", "item_exchange_id", "item_id", "lock", "modified_date", "rate",
                    "status", "to_unit", "update_by", "version", "whole_quantity_only")),
            Map.entry("item_standard_cost_history", Set.of(
                    "company_id", "create_by", "create_date", "id", "item_id", "modified_date",
                    "new_standard_cost", "old_standard_cost", "pricing_method", "source", "status", "update_by",
                    "version")),
            Map.entry("item_expiry_policy_history", Set.of(
                    "company_id", "create_by", "create_date", "expiry_calculation_method", "expiry_days", "expiry_managed",
                    "id", "item_id", "modified_date", "policy_version", "reason", "source",
                    "status", "update_by", "version")));

    private static final ObjectMapper SYNC_JSON = new ObjectMapper().findAndRegisterModules()
            .enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    /** Một query theo tập cha; JSON dạng chuỗi giữ nguyên NUMERIC 38,12 qua Kafka. */
    public Map<Long, String> catalogSnapshots(Long companyId, Set<Long> itemIds) {
        if (itemIds.isEmpty()) return Map.of();
        List<String> selects = new ArrayList<>();
        for (String table : SYNC_TABLES) {
            String parent = "item".equals(table) ? "id" : "item_id";
            selects.add("SELECT r." + parent + " AS item_id,'" + table + "' AS kind,to_jsonb(r) AS row_data FROM "
                    + getDBSchema() + "." + table + " r WHERE r.company_id=:company AND r." + parent + " IN (:ids)");
        }
        return jdbcTemplate.query("WITH rows AS (" + String.join(" UNION ALL ", selects) + """
                ), grouped AS (
                    SELECT item_id,kind,jsonb_agg(row_data ORDER BY (row_data->>'id')::bigint) AS rows
                    FROM rows GROUP BY item_id,kind
                ) SELECT item_id,(jsonb_build_object('item_attribute','[]'::jsonb,'item_exchange','[]'::jsonb,
                    'item_packaging','[]'::jsonb,'item_exchange_history','[]'::jsonb,
                    'item_standard_cost_history','[]'::jsonb,'item_expiry_policy_history','[]'::jsonb)
                    || jsonb_object_agg(kind,rows))::text AS snapshot FROM grouped GROUP BY item_id
                """, Map.of("company", companyId, "ids", itemIds), result -> {
            Map<Long, String> snapshots = new LinkedHashMap<>();
            while (result.next()) snapshots.put(result.getLong(1), result.getString(2));
            return snapshots;
        });
    }

    public Map<String, List<Map<String, Object>>> readCatalogSnapshot(String snapshot) {
        if (snapshot == null || snapshot.length() > 16_000_000) {
            throw new IllegalArgumentException("Invalid Item sync snapshot");
        }
        try {
            Map<String, List<Map<String, Object>>> result = SYNC_JSON.readValue(snapshot,
                    new TypeReference<Map<String, List<Map<String, Object>>>>() { });
            if (!SYNC_TABLES.containsAll(result.keySet()) || !result.containsKey("item")
                    || result.get("item") == null || result.get("item").size() != 1
                    || result.values().stream().anyMatch(rows -> rows == null || rows.size() > 20000)) {
                throw new IllegalArgumentException("Invalid Item sync tables");
            }
            return result;
        } catch (JsonProcessingException invalid) {
            throw new IllegalArgumentException("Invalid Item sync JSON", invalid);
        }
    }

    /** Bỏ bảng/trường không gửi; [] thay tập cấu hình, history chỉ bổ sung và không bị xóa. */
    public void applyCatalogSnapshot(Long companyId, Long itemId, String snapshot, boolean parent) {
        Map<String, List<Map<String, Object>>> tables = readCatalogSnapshot(snapshot);
        Map<String, Object> sourceItem = tables.get("item").getFirst();
        if (!Objects.equals(number(sourceItem.get("company_id")), companyId)
                || !Objects.equals(number(sourceItem.get("id")), itemId)) {
            throw new IllegalArgumentException("Item sync identity mismatch");
        }
        Map<String, List<String>> metadata = jdbcTemplate.query("""
                SELECT table_name,column_name FROM information_schema.columns
                WHERE table_schema=:schema AND table_name IN (:tables) ORDER BY table_name,ordinal_position
                """, Map.of("schema", getDBSchema(), "tables", SYNC_TABLES), result -> {
            Map<String, List<String>> columns = new LinkedHashMap<>();
            while (result.next()) columns.computeIfAbsent(result.getString(1), ignored -> new ArrayList<>()).add(result.getString(2));
            return columns;
        });
        for (String table : SYNC_TABLES) {
            if (!tables.containsKey(table) || !parent && "item".equals(table)) continue;
            List<Map<String, Object>> rows = tables.get(table);
            Set<Long> ids = new HashSet<>();
            for (Map<String, Object> row : rows) {
                Long id = number(row.get("id"));
                if (id == null || id <= 0 || !ids.add(id)
                        || !companyId.equals(number(row.get("company_id")))
                        || !"item".equals(table) && !itemId.equals(number(row.get("item_id")))) {
                    throw new IllegalArgumentException("Item sync row scope mismatch: " + table);
                }
            }
            List<String> columns = metadata.get(table);
            if (columns == null || !columns.containsAll(List.of("id", "company_id"))) {
                throw new IllegalStateException("Item sync schema unavailable: " + table);
            }
            String target = getDBSchema() + "." + table;
            Map<String, Object> params = new LinkedHashMap<>();
            params.put("company", companyId);
            params.put("item", itemId);
            params.put("ids", ids.isEmpty() ? Set.of(0L) : ids);
            params.put("data", encodeSyncRows(rows));
            String owner = "item".equals(table) ? "id" : "item_id";
            List<Long> conflicts = jdbcTemplate.queryForList("SELECT id FROM " + target
                    + " WHERE id IN (:ids) AND (company_id<>:company OR " + owner + "<>:item) FOR UPDATE", params, Long.class);
            if (!conflicts.isEmpty()) throw new IllegalArgumentException("Item sync ID collision: " + table);
            String source = "jsonb_populate_recordset(NULL::" + target + ",CAST(:data AS jsonb))";
            if (!"item".equals(table) && !table.endsWith("history")) {
                jdbcTemplate.update("DELETE FROM " + target + " WHERE company_id=:company AND item_id=:item AND id NOT IN (:ids)", params);
            }
            if (rows.isEmpty()) continue;
            // Chỉ gán các cột thực sự có trong snapshot, không biến field vắng thành NULL.
            Set<String> fields = new HashSet<>(rows.getFirst().keySet());
            if (rows.stream().anyMatch(row -> !row.keySet().equals(fields))) {
                throw new IllegalArgumentException("Item sync rows have inconsistent fields: " + table);
            }
            Set<String> required = new HashSet<>(fields);
            required.retainAll(SYNC_COLUMNS.get(table));
            if (!columns.containsAll(required)) throw new IllegalStateException("Missing shared Item sync columns: " + table);
            List<String> writable = columns.stream().filter(fields::contains).toList();
            List<String> mutable = writable.stream().filter(column -> !Set.of("id", "company_id", "create_date", "create_by", "version").contains(column)).toList();
            String names = writable.stream().map(column -> "\"" + column + "\"").collect(Collectors.joining(","));
            String selected = writable.stream().map(column -> "s.\"" + column + "\"").collect(Collectors.joining(","));
            if (!mutable.isEmpty()) {
                String assignments = mutable.stream().map(column -> "\"" + column + "\"=s.\"" + column + "\"").collect(Collectors.joining(","));
                if (!table.endsWith("history") && columns.contains("version")) assignments += ",version=coalesce(t.version,0)+1";
                String differences = mutable.stream().map(column -> "t.\"" + column + "\" IS DISTINCT FROM s.\"" + column + "\"").collect(Collectors.joining(" OR "));
                if (table.endsWith("history")) {
                    Long changed = jdbcTemplate.queryForObject("SELECT count(*) FROM " + target + " t JOIN " + source
                            + " s ON s.company_id=t.company_id AND s.id=t.id WHERE " + differences, params, Long.class);
                    if (changed == null || changed > 0) throw new IllegalArgumentException("Conflicting immutable Item history: " + table);
                } else {
                    jdbcTemplate.update("UPDATE " + target + " t SET " + assignments + " FROM " + source
                            + " s WHERE t.company_id=s.company_id AND t.id=s.id AND (" + differences + ")", params);
                }
            }
            jdbcTemplate.update("INSERT INTO " + target + " (" + names + ") SELECT " + selected + " FROM " + source
                    + " s WHERE NOT EXISTS (SELECT 1 FROM " + target + " t WHERE t.company_id=s.company_id AND t.id=s.id)", params);
        }
    }

    public void validateSnapshotPolicy(String snapshot) {
        ItemDTO item = snapshotItem(snapshot);
        List<Map<String, Object>> policies = readCatalogSnapshot(snapshot).get("item_expiry_policy_history");
        if (policies != null && item.getExpiryPolicyVersion() != null) {
            List<Map<String, Object>> current = policies.stream()
                    .filter(row -> Objects.equals(number(row.get("policy_version")), item.getExpiryPolicyVersion())).toList();
            if (current.size() != 1 || !Objects.equals(current.getFirst().get("expiry_managed"), item.getExpiryManaged())
                    || !Objects.equals(current.getFirst().get("expiry_calculation_method"), item.getExpiryCalculationMethod())
                    || !Objects.equals(number(current.getFirst().get("expiry_days")), item.getExpiryDays() == null ? null : item.getExpiryDays().longValue())) {
                throw new IllegalArgumentException("Item expiry policy snapshot mismatch");
            }
        }
    }

    public ItemDTO snapshotItem(String snapshot) {
        return SYNC_JSON.convertValue(syncProperties(readCatalogSnapshot(snapshot).get("item").getFirst()), ItemDTO.class);
    }

    public List<ItemExchangeDTO> snapshotExchanges(String snapshot) {
        return readCatalogSnapshot(snapshot).getOrDefault("item_exchange", List.of()).stream()
                .map(row -> SYNC_JSON.convertValue(syncProperties(row), ItemExchangeDTO.class)).toList();
    }

    private static Map<String, Object> syncProperties(Map<String, Object> row) {
        Map<String, Object> properties = new LinkedHashMap<>();
        row.forEach((column, value) -> {
            StringBuilder field = new StringBuilder();
            boolean upper = false;
            for (char character : column.toCharArray()) {
                if (character == '_') upper = true;
                else {
                    field.append(upper ? Character.toUpperCase(character) : character);
                    upper = false;
                }
            }
            properties.put(field.toString(), value);
        });
        return properties;
    }

    private static Long number(Object value) {
        if (value instanceof BigDecimal number) return number.longValueExact();
        if (value instanceof BigInteger number) return number.longValueExact();
        if (value instanceof Double || value instanceof Float) throw new IllegalArgumentException("Item sync ID must be an integer");
        return value instanceof Number number ? number.longValue() : null;
    }

    private static String encodeSyncRows(List<Map<String, Object>> rows) {
        try {
            return SYNC_JSON.writeValueAsString(rows);
        } catch (JsonProcessingException invalid) {
            throw new IllegalArgumentException("Invalid Item sync rows", invalid);
        }
    }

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
