package com.xdp.inv.repository.custom;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.request.ItemWarehouseAvailabilityListRequest;
import com.xdp.inv.dto.response.ItemWarehouseAvailabilityListResponse;
import com.xdp.inv.dto.response.ItemWarehouseAvailabilitySummary;
import com.xdp.scm_inv.sdk.dto.request.ItemWarehouseAvailabilityRequest;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityResponse;
import com.xdp.scm_inv.sdk.dto.response.ItemWarehouseAvailabilityRow;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;

/**
 * Đọc bảng tồn chính thức và sổ giữ trong cùng một snapshot PostgreSQL.
 *
 * <p>Query gom tồn hiện tại, tổng giữ và movement lịch sử theo cùng bucket
 * item/site/warehouse/location/locationType. Chỉ tổng hợp số giữ theo loại,
 * không nạp chi tiết allocation/phiếu và không có bước lấy mã từ service khác.</p>
 *
 * <p>Không dùng snapshot onHand/available trong history để tính tồn quá khứ.
 * Nguồn ngày chỉ quyết định số tồn; số giữ luôn là hiện tại.
 * Khả dụng = số tồn đã chọn - số giữ, không ghi lại số dư hoặc allocation.</p>
 */
@Repository
@RequiredArgsConstructor
public class ItemWarehouseAvailabilityRepo {

    private final NamedParameterJdbcTemplate jdbc;

    private final ObjectMapper objectMapper;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema = "scm_inv_service";

    /**
     * Thực hiện một SELECT để trả trang dữ liệu và tổng số bucket, kể cả khi trang rỗng.
     *
     * @param companyId  tenant đã được service kiểm tra
     * @param request    bộ lọc ID và phân trang
     * @param toDate     cuối kỳ exclusive đã được service resolve; null khi chỉ đọc hiện tại
     * @param historical có yêu cầu ngày, cần cộng movement từ bảng history
     */
    @Transactional(readOnly = true)
    /** Giai đoạn 2: bản cũ đọc danh mục Kho, giữ để đối chiếu.
    public ItemWarehouseAvailabilityResponse search(
            Long companyId,
            ItemWarehouseAvailabilityRequest request,
            Instant toDate,
            boolean historical
    ) {
        if (!schema.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
            throw new IllegalStateException("Invalid Inventory schema configuration");
        }

        // Bind timestamptz theo UTC để giữ nguyên Instant, không phụ thuộc timezone của JVM.
        OffsetDateTime fromDateParameter = request.getFromDate() == null
                ? null : request.getFromDate().atOffset(ZoneOffset.UTC);
        OffsetDateTime toDateParameter = toDate == null ? null : toDate.atOffset(ZoneOffset.UTC);

        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("companyId", companyId)
                .addValue("fromDate", fromDateParameter, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("toDate", toDateParameter, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("limit", request.getSize())
                .addValue("offset", (long) request.getPage() * request.getSize());

        // Cùng điều kiện bucket cho master, allocation và history; mọi ID đều được bind.
        StringBuilder bucketFilters = new StringBuilder();
        appendIdFilter(bucketFilters, parameters, "item_id", "itemIds", request.getItemIds());
        appendIdFilter(bucketFilters, parameters, "site_id", "siteIds", request.getSiteIds());
        appendIdFilter(bucketFilters, parameters, "warehouse_id", "warehouseIds", request.getWarehouseIds());
        appendIdFilter(bucketFilters, parameters, "location_id", "locationIds", request.getLocationIds());

        // Không có ngày thì dùng CTE rỗng, không chạm bảng history của công ty.
        String historySql = historical ? HISTORY_STOCK_SQL : EMPTY_HISTORY_STOCK_SQL;
        String onHandSql = historical ? "COALESCE(h.on_hand, 0)" : "COALESCE(c.on_hand, 0)";
        String sql = ("WITH " + CURRENT_STOCK_AND_HOLDS_SQL + historySql + BUCKETS_SQL + PAGE_SQL
                + AVAILABILITY_ROWS_SQL + AVAILABILITY_RESULT_SQL)
                .replace("{bucketSource}", "page")
                .replace("{onHand}", onHandSql)
                .replace("{filters}", bucketFilters)
                .replace("scm_inv_service", schema);

        return jdbc.queryForObject(sql, parameters, (rs, rowNum) -> {
            ItemWarehouseAvailabilityResponse response = new ItemWarehouseAvailabilityResponse();
            response.setTotalElements(rs.getLong("total_elements"));

            try {
                response.setContent(objectMapper.readValue(
                        rs.getString("content"),
                        new TypeReference<List<ItemWarehouseAvailabilityRow>>() {
                        }
                ));
            } catch (JsonProcessingException failure) {
                throw new SQLException("Cannot map Inventory availability response", failure);
            }

            return response;
        });
    }
     */
    public ItemWarehouseAvailabilityResponse search(
            Long companyId,
            ItemWarehouseAvailabilityRequest request,
            Instant toDate,
            boolean historical
    ) {
        if (!schema.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
            throw new IllegalStateException("Invalid Inventory schema configuration");
        }

        // Bind timestamptz theo UTC để giữ nguyên Instant, không phụ thuộc timezone của JVM.
        OffsetDateTime fromDateParameter = request.getFromDate() == null
                ? null : request.getFromDate().atOffset(ZoneOffset.UTC);
        OffsetDateTime toDateParameter = toDate == null ? null : toDate.atOffset(ZoneOffset.UTC);

        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("companyId", companyId)
                .addValue("fromDate", fromDateParameter, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("toDate", toDateParameter, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("limit", request.getSize())
                .addValue("offset", (long) request.getPage() * request.getSize());

        // Cùng điều kiện bucket cho master, allocation và history; mọi ID đều được bind.
        StringBuilder bucketFilters = new StringBuilder();
        appendIdFilter(bucketFilters, parameters, "item_id", "itemIds", request.getItemIds());
        appendIdFilter(bucketFilters, parameters, "site_id", "siteIds", request.getSiteIds());
        appendIdFilter(bucketFilters, parameters, "warehouse_id", "warehouseIds", request.getWarehouseIds());
        appendIdFilter(bucketFilters, parameters, "location_id", "locationIds", request.getLocationIds());

        // Không có ngày thì dùng CTE rỗng, không chạm bảng history của công ty.
        String historySql = historical ? HISTORY_STOCK_SQL : EMPTY_HISTORY_STOCK_SQL;
        String onHandSql = historical ? "COALESCE(h.on_hand, 0)" : "COALESCE(c.on_hand, 0)";
        String sql = ("WITH " + CURRENT_STOCK_AND_HOLDS_SQL + historySql + BUCKETS_SQL + PAGE_SQL
                + AVAILABILITY_ROWS_SQL + AVAILABILITY_RESULT_SQL)
                .replace("{bucketSource}", "page")
                .replace("{onHand}", onHandSql)
                .replace("{filters}", bucketFilters)
                .replace("scm_inv_service", schema);

        return jdbc.queryForObject(sql, parameters, (rs, rowNum) -> {
            ItemWarehouseAvailabilityResponse response = new ItemWarehouseAvailabilityResponse();
            response.setTotalElements(rs.getLong("total_elements"));

            try {
                response.setContent(objectMapper.readValue(
                        rs.getString("content"),
                        new TypeReference<List<ItemWarehouseAvailabilityRow>>() {
                        }
                ));
            } catch (JsonProcessingException failure) {
                throw new SQLException("Cannot map Inventory availability response", failure);
            }

            return response;
        });
    }

    /** Bản cũ tính metadata/summary tại SQL; bản mới chỉ đọc bucket sau khi service resolve danh mục. */
    @Transactional(readOnly = true)
    /** Giai đoạn 2: bản cũ đọc danh mục Kho, giữ để đối chiếu.
    public ItemWarehouseAvailabilityListResponse list(
            Long companyId,
            ItemWarehouseAvailabilityListRequest request,
            Instant toDate,
            boolean historical
    ) {
        if (!schema.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
            throw new IllegalStateException("Invalid Inventory schema configuration");
        }

        OffsetDateTime fromDateParameter = request.getFromDate() == null
                ? null : request.getFromDate().atOffset(ZoneOffset.UTC);
        OffsetDateTime toDateParameter = toDate == null ? null : toDate.atOffset(ZoneOffset.UTC);
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("companyId", companyId)
                .addValue("fromDate", fromDateParameter, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("toDate", toDateParameter, Types.TIMESTAMP_WITH_TIMEZONE);

        StringBuilder filters = new StringBuilder();
        appendIdFilter(filters, parameters, "item_id", "itemIds", request.getItemIds());
        appendIdFilter(filters, parameters, "site_id", "siteIds", request.getSiteIds());
        appendIdFilter(filters, parameters, "warehouse_id", "warehouseIds", request.getWarehouseIds());
        appendIdFilter(filters, parameters, "location_id", "locationIds", request.getLocationIds());
        appendCodeFilter(filters, parameters, "item_id", "item", "itemCodes", request.getItemCodes());
        appendCodeFilter(filters, parameters, "site_id", "site", "siteCodes", request.getSiteCodes());
        appendCodeFilter(filters, parameters, "warehouse_id", "warehouse",
                "warehouseCodes", request.getWarehouseCodes());
        appendCodeFilter(filters, parameters, "location_id", "warehouse_location",
                "locationCodes", request.getLocationCodes());

        // Các cột GROUP BY chỉ đến từ enum; dữ liệu lọc luôn được bind.
        String summaryColumns = switch (request.getModeSum()) {
            case SITE -> SITE_COLUMNS;
            case ITEM -> ITEM_COLUMNS;
            case WAREHOUSE -> WAREHOUSE_COLUMNS;
            case SITE_ITEM -> SITE_COLUMNS + ", " + ITEM_COLUMNS;
            case SITE_WAREHOUSE_ITEM -> WAREHOUSE_COLUMNS + ", " + ITEM_COLUMNS;
            case NONE -> null;
        };
        String summarySql = summaryColumns == null ? "'[]'::jsonb" : SUMMARY_SQL.replace("{group}", summaryColumns);
        String sql = ("WITH " + CURRENT_STOCK_AND_HOLDS_SQL
                + (historical ? HISTORY_STOCK_SQL : EMPTY_HISTORY_STOCK_SQL) + BUCKETS_SQL
                + AVAILABILITY_ROWS_SQL + AVAILABILITY_RESULT_SQL + ", " + summarySql + " AS summary")
                .replace("{onHand}", historical ? "COALESCE(h.on_hand, 0)" : "COALESCE(c.on_hand, 0)")
                .replace("{bucketSource}", "buckets")
                .replace("{filters}", filters)
                .replace("scm_inv_service", schema);

        return jdbc.queryForObject(sql, parameters, (rs, rowNum) -> {
            ItemWarehouseAvailabilityListResponse response = new ItemWarehouseAvailabilityListResponse();
            response.setModeSum(request.getModeSum());
            response.setTotalElements(rs.getLong("total_elements"));
            try {
                response.setContent(objectMapper.readValue(rs.getString("content"),
                        new TypeReference<List<ItemWarehouseAvailabilityRow>>() {
                        }));
                response.setSummary(objectMapper.readValue(rs.getString("summary"),
                        new TypeReference<List<ItemWarehouseAvailabilitySummary>>() {
                        }));
            } catch (JsonProcessingException failure) {
                throw new SQLException("Cannot map Inventory availability list response", failure);
            }

            return response;
        });
    }
     */
    public ItemWarehouseAvailabilityListResponse list(
            Long companyId,
            ItemWarehouseAvailabilityListRequest request,
            Instant toDate,
            boolean historical
    ) {
        // Guard bổ sung cho caller nội bộ: code chưa resolve không được âm thầm thành không lọc.
        requireResolvedIds(request.getItemCodes(), request.getItemIds());
        requireResolvedIds(request.getSiteCodes(), request.getSiteIds());
        requireResolvedIds(request.getWarehouseCodes(), request.getWarehouseIds());
        requireResolvedIds(request.getLocationCodes(), request.getLocationIds());
        if (!schema.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
            throw new IllegalStateException("Invalid Inventory schema configuration");
        }

        OffsetDateTime fromDateParameter = request.getFromDate() == null
                ? null : request.getFromDate().atOffset(ZoneOffset.UTC);
        OffsetDateTime toDateParameter = toDate == null ? null : toDate.atOffset(ZoneOffset.UTC);
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("companyId", companyId)
                .addValue("fromDate", fromDateParameter, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("toDate", toDateParameter, Types.TIMESTAMP_WITH_TIMEZONE);

        StringBuilder filters = new StringBuilder();
        appendIdFilter(filters, parameters, "item_id", "itemIds", request.getItemIds());
        appendIdFilter(filters, parameters, "site_id", "siteIds", request.getSiteIds());
        appendIdFilter(filters, parameters, "warehouse_id", "warehouseIds", request.getWarehouseIds());
        appendIdFilter(filters, parameters, "location_id", "locationIds", request.getLocationIds());

        String sql = ("WITH " + CURRENT_STOCK_AND_HOLDS_SQL
                + (historical ? HISTORY_STOCK_SQL : EMPTY_HISTORY_STOCK_SQL) + BUCKETS_SQL
                + AVAILABILITY_ROWS_SQL + AVAILABILITY_RESULT_SQL + ", '[]'::jsonb AS summary")
                .replace("{onHand}", historical ? "COALESCE(h.on_hand, 0)" : "COALESCE(c.on_hand, 0)")
                .replace("{bucketSource}", "buckets")
                .replace("{filters}", filters)
                .replace("scm_inv_service", schema);

        return jdbc.queryForObject(sql, parameters, (rs, rowNum) -> {
            ItemWarehouseAvailabilityListResponse response = new ItemWarehouseAvailabilityListResponse();
            response.setModeSum(request.getModeSum());
            response.setTotalElements(rs.getLong("total_elements"));
            try {
                response.setContent(objectMapper.readValue(rs.getString("content"),
                        new TypeReference<>() {
                        }));
                response.setSummary(objectMapper.readValue(rs.getString("summary"),
                        new TypeReference<>() {
                        }));
            } catch (JsonProcessingException failure) {
                throw new SQLException("Cannot map Inventory availability list response", failure);
            }

            return response;
        });
    }

    /** Tên cột/parameter chỉ đến từ các lời gọi cố định ở trên; giá trị ID không được nối vào SQL. */
    private void appendIdFilter(
            StringBuilder sql,
            MapSqlParameterSource parameters,
            String column,
            String name,
            Set<Long> ids
    ) {
        if (ids != null && !ids.isEmpty()) {
            sql.append(" AND s.").append(column).append(" IN (:").append(name).append(")");
            parameters.addValue(name, ids);
        }
    }

    /** Giai đoạn 2: bản cũ đọc danh mục Kho, giữ để đối chiếu.
    private void appendCodeFilter(
            StringBuilder sql,
            MapSqlParameterSource parameters,
            String column,
            String table,
            String name,
            Set<String> codes
    ) {
        if (codes != null && !codes.isEmpty()) {
            sql.append(" AND s.").append(column)
                    .append(" IN (SELECT id FROM scm_inv_service.").append(table)
                    .append(" WHERE company_id = :companyId AND code IN (:").append(name).append("))");
            parameters.addValue(name, codes);
        }
    }
     */


    // Các số dư được gom trước phân trang; allocation con chỉ đóng góp remaining của chính nó.
    private static final String CURRENT_STOCK_AND_HOLDS_SQL = """
            current_stock AS (
                SELECT
                    s.item_id, s.site_id, s.warehouse_id, s.location_id, s.location_type,
                    MAX(s.unit) AS unit,
                    SUM(COALESCE(s.on_hand, 0)) AS on_hand,
                    SUM(COALESCE(s.allocated, 0)) AS allocated
                FROM scm_inv_service.item_warehouse s
                WHERE s.company_id = :companyId
                    AND s.status = 1
                    {filters}
                GROUP BY s.item_id, s.site_id, s.warehouse_id, s.location_id, s.location_type
            ), active_allocations AS (
                SELECT
                    s.item_id, s.site_id, s.warehouse_id, s.location_id, s.location_type,
                    s.type, s.remaining_quantity
                FROM scm_inv_service.item_warehouse_allocation s
                WHERE s.company_id = :companyId
                    AND s.status = 1
                    AND s.state IN ('HOLD', 'CONFIRMED')
                    AND s.remaining_quantity > 0
                    {filters}
            ), holds AS (
                SELECT
                    item_id, site_id, warehouse_id, location_id, location_type,
                    SUM(remaining_quantity) AS remaining,
                    SUM(remaining_quantity) FILTER (WHERE type = 'SO') AS so,
                    SUM(remaining_quantity) FILTER (WHERE type = 'DO') AS delivery,
                    SUM(remaining_quantity) FILTER (WHERE type IN ('GI', 'REQ_GI')) AS gi
                FROM active_allocations
                GROUP BY item_id, site_id, warehouse_id, location_id, location_type
            ), history_stock AS (
            """;

    // SUM các movement có dấu: snapshot on_hand/available có thể đã cũ sau replay/backdate.
    // Phiếu đảo vẫn được cộng theo command; không loại dòng chỉ vì cancelled=true.
    // Số tồn cuối khoảng phải gồm cả lượng trước fromDate, không chỉ net movement trong khoảng.
    private static final String HISTORY_STOCK_SQL = """
                SELECT
                    s.item_id, s.site_id, s.warehouse_id, s.location_id, s.location_type,
                    MAX(s.unit) AS unit,
                    COALESCE(SUM(
                        CASE WHEN s.command = 'INCREASE' THEN s.quantity ELSE -s.quantity END
                    ) FILTER (WHERE s.trans_date < :fromDate), 0)
                    + COALESCE(SUM(
                        CASE WHEN s.command = 'INCREASE' THEN s.quantity ELSE -s.quantity END
                    ) FILTER (
                        WHERE CAST(:fromDate AS timestamptz) IS NULL OR s.trans_date >= :fromDate
                    ), 0) AS on_hand
                FROM scm_inv_service.item_warehouse_history s
                JOIN scm_inv_service.inv_header doc
                    ON doc.company_id = s.company_id
                    AND doc.id = s.inv_header_id
                    AND doc.status = 1
                WHERE s.company_id = :companyId
                    AND s.status = 1
                    AND s.trans_date < :toDate
                    AND s.command IN ('INCREASE', 'DECREASE')
                    {filters}
                    AND COALESCE(doc.data::text, '')
                        !~ '"wms(Gi|Transfer)ExecutionState"[[:space:]]*:[[:space:]]*"RELEASED"'
                GROUP BY s.item_id, s.site_id, s.warehouse_id, s.location_id, s.location_type
                """;

    // Giữ cùng cấu trúc cột cho nhánh hiện tại mà không phát sinh truy vấn bảng history.
    private static final String EMPTY_HISTORY_STOCK_SQL = """
                SELECT
                    NULL::bigint AS item_id,
                    NULL::bigint AS site_id,
                    NULL::bigint AS warehouse_id,
                    NULL::bigint AS location_id,
                    NULL::varchar AS location_type,
                    NULL::varchar AS unit,
                    0::numeric AS on_hand
                WHERE FALSE
                """;

    // Hợp các nguồn trước khi phân trang hoặc gom nhà máy để không bỏ bucket chỉ còn history/allocation.
    private static final String BUCKETS_SQL = """
            ), buckets AS (
                SELECT item_id, site_id, warehouse_id, location_id, location_type FROM current_stock
                UNION
                SELECT item_id, site_id, warehouse_id, location_id, location_type FROM history_stock
                UNION
                SELECT item_id, site_id, warehouse_id, location_id, location_type FROM holds
            """;

    private static final String PAGE_SQL = """
            ), page AS (
                SELECT *
                FROM buckets
                ORDER BY item_id, site_id, warehouse_id, location_id NULLS FIRST, location_type NULLS FIRST
                LIMIT :limit OFFSET :offset
            """;

    /** Giai đoạn 2: bản cũ đọc danh mục Kho, giữ để đối chiếu.
    private static final String AVAILABILITY_ROWS_SQL = """
            ), rows AS (
                SELECT
                    b.item_id AS "itemId",
                    i.code AS "itemCode",
                    i.name AS "itemName",
                    b.site_id AS "siteId",
                    site.code AS "siteCode",
                    site.name AS "siteName",
                    b.warehouse_id AS "warehouseId",
                    w.code AS "warehouseCode",
                    w.name AS "warehouseName",
                    b.location_id AS "locationId",
                    loc.code AS "locationCode",
                    loc.name AS "locationName",
                    b.location_type AS "locationType",
                    COALESCE(c.unit, h.unit, i.unit) AS unit,
                    {onHand} AS "onHand",
                    COALESCE(c.allocated, a.remaining, 0) AS allocated,
                    {onHand} - COALESCE(c.allocated, a.remaining, 0) AS available,
                    NULLIF(a.so, 0) AS "allocatedSo",
                    NULLIF(a.delivery, 0) AS "allocatedDo",
                    NULLIF(a.gi, 0) AS "allocatedGi"
                FROM {bucketSource} b
                LEFT JOIN current_stock c
                    ON c.item_id = b.item_id
                    AND c.site_id = b.site_id
                    AND c.warehouse_id = b.warehouse_id
                    AND c.location_id IS NOT DISTINCT FROM b.location_id
                    AND c.location_type IS NOT DISTINCT FROM b.location_type
                LEFT JOIN history_stock h
                    ON h.item_id = b.item_id
                    AND h.site_id = b.site_id
                    AND h.warehouse_id = b.warehouse_id
                    AND h.location_id IS NOT DISTINCT FROM b.location_id
                    AND h.location_type IS NOT DISTINCT FROM b.location_type
                LEFT JOIN holds a
                    ON a.item_id = b.item_id
                    AND a.site_id = b.site_id
                    AND a.warehouse_id = b.warehouse_id
                    AND a.location_id IS NOT DISTINCT FROM b.location_id
                    AND a.location_type IS NOT DISTINCT FROM b.location_type
                LEFT JOIN scm_inv_service.item i
                    ON i.company_id = :companyId AND i.id = b.item_id
                LEFT JOIN scm_inv_service.site site
                    ON site.company_id = :companyId AND site.id = b.site_id
                LEFT JOIN scm_inv_service.warehouse w
                    ON w.company_id = :companyId AND w.id = b.warehouse_id
                LEFT JOIN scm_inv_service.warehouse_location loc
                    ON loc.company_id = :companyId AND loc.id = b.location_id
            )
            """;
     */
    private static final String AVAILABILITY_ROWS_SQL = """
            ), rows AS (
                SELECT
                    b.item_id AS "itemId",
                    NULL::text AS "itemCode",
                    NULL::text AS "itemName",
                    b.site_id AS "siteId",
                    NULL::text AS "siteCode",
                    NULL::text AS "siteName",
                    b.warehouse_id AS "warehouseId",
                    NULL::text AS "warehouseCode",
                    NULL::text AS "warehouseName",
                    b.location_id AS "locationId",
                    NULL::text AS "locationCode",
                    NULL::text AS "locationName",
                    b.location_type AS "locationType",
                    COALESCE(c.unit, h.unit) AS unit,
                    {onHand} AS "onHand",
                    COALESCE(c.allocated, a.remaining, 0) AS allocated,
                    {onHand} - COALESCE(c.allocated, a.remaining, 0) AS available,
                    NULLIF(a.so, 0) AS "allocatedSo",
                    NULLIF(a.delivery, 0) AS "allocatedDo",
                    NULLIF(a.gi, 0) AS "allocatedGi"
                FROM {bucketSource} b
                LEFT JOIN current_stock c
                    ON c.item_id = b.item_id
                    AND c.site_id = b.site_id
                    AND c.warehouse_id = b.warehouse_id
                    AND c.location_id IS NOT DISTINCT FROM b.location_id
                    AND c.location_type IS NOT DISTINCT FROM b.location_type
                LEFT JOIN history_stock h
                    ON h.item_id = b.item_id
                    AND h.site_id = b.site_id
                    AND h.warehouse_id = b.warehouse_id
                    AND h.location_id IS NOT DISTINCT FROM b.location_id
                    AND h.location_type IS NOT DISTINCT FROM b.location_type
                LEFT JOIN holds a
                    ON a.item_id = b.item_id
                    AND a.site_id = b.site_id
                    AND a.warehouse_id = b.warehouse_id
                    AND a.location_id IS NOT DISTINCT FROM b.location_id
                    AND a.location_type IS NOT DISTINCT FROM b.location_type
            )
            """;

    private static final String AVAILABILITY_RESULT_SQL = """
            SELECT
                (SELECT COUNT(*) FROM buckets) AS total_elements,
                COALESCE((
                    SELECT jsonb_agg(to_jsonb(r) ORDER BY
                        r."itemId", r."siteId", r."warehouseId",
                        r."locationId" NULLS FIRST, r."locationType" NULLS FIRST
                    )
                    FROM rows r
                ), '[]'::jsonb) AS content
            """;
    /** Giai đoạn 2: SQL summary cũ; summary mới map MD và cộng toàn bộ bucket tại service.
    private static final String SITE_COLUMNS = "\"siteId\", \"siteCode\", \"siteName\"";
    private static final String ITEM_COLUMNS = "\"itemId\", \"itemCode\", \"itemName\"";
    private static final String WAREHOUSE_COLUMNS =
            SITE_COLUMNS + ", " + "\"warehouseId\", \"warehouseCode\", \"warehouseName\"";

    // Summary lấy từ cùng các dòng chi tiết trong một snapshot.
    private static final String SUMMARY_SQL = """
            COALESCE((
                SELECT jsonb_agg(to_jsonb(g) ORDER BY {group}, unit)
                FROM (
                    SELECT {group}, unit, SUM("onHand") AS "onHand",
                        SUM(allocated) AS allocated, SUM(available) AS available
                    FROM rows
                    GROUP BY {group}, unit
                ) g
            ), '[]'::jsonb)
            """;
     */

    private void requireResolvedIds(Set<String> codes, Set<Long> ids) {
        if (codes != null && !codes.isEmpty() && (ids == null || ids.isEmpty())) {
            throw new IllegalArgumentException("Resolve catalog codes through MD before reading stock");
        }
    }
}
