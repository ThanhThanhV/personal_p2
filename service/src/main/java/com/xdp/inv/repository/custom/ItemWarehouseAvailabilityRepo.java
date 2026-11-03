package com.xdp.inv.repository.custom;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.request.ItemWarehousePspAvailabilityRequest;
import com.xdp.inv.dto.response.ItemWarehousePspAvailabilityResponse;
import com.xdp.inv.dto.response.ItemWarehousePspAvailabilityRow;
import com.xdp.inv.dto.response.ItemWarehousePspAvailabilityTotal;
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
        String sql = ("WITH " + CURRENT_STOCK_AND_HOLDS_SQL + historySql + BUCKETS_SQL + PAGED_AVAILABILITY_SQL)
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

    /** Đọc trọn danh sách PSP và tổng nhà máy bằng một SELECT, không gọi API hoặc query theo từng dòng. */
    @Transactional(readOnly = true)
    public ItemWarehousePspAvailabilityResponse searchPsp(
            Long companyId,
            ItemWarehousePspAvailabilityRequest request,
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
                .addValue("itemCodes", request.getItemCodes())
                .addValue("siteCodes", request.getSiteCodes())
                .addValue("fromDate", fromDateParameter, Types.TIMESTAMP_WITH_TIMEZONE)
                .addValue("toDate", toDateParameter, Types.TIMESTAMP_WITH_TIMEZONE);

        // Resolve mã trong đúng tenant trước khi đọc tồn; mọi nguồn áp dụng cùng tập item/site.
        String filters = " AND s.item_id IN (SELECT id FROM requested_items)"
                + " AND s.site_id IN (SELECT id FROM requested_sites)";
        String sql = (PSP_REQUESTED_CODES_SQL + CURRENT_STOCK_AND_HOLDS_SQL
                + (historical ? HISTORY_STOCK_SQL : EMPTY_HISTORY_STOCK_SQL) + BUCKETS_SQL + PSP_AVAILABILITY_SQL)
                .replace("{onHand}", historical ? "COALESCE(h.on_hand, 0)" : "COALESCE(c.on_hand, 0)")
                .replace("{filters}", filters)
                .replace("scm_inv_service", schema);

        return jdbc.queryForObject(sql, parameters, (rs, rowNum) -> {
            ItemWarehousePspAvailabilityResponse response = new ItemWarehousePspAvailabilityResponse();
            response.setTotalElements(rs.getLong("total_elements"));
            try {
                response.setContent(objectMapper.readValue(rs.getString("content"),
                        new TypeReference<List<ItemWarehousePspAvailabilityRow>>() {
                        }));
                response.setTotalsBySite(objectMapper.readValue(rs.getString("totals_by_site"),
                        new TypeReference<List<ItemWarehousePspAvailabilityTotal>>() {
                        }));
            } catch (JsonProcessingException failure) {
                throw new SQLException("Cannot map Inventory PSP availability response", failure);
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

    private static final String PAGED_AVAILABILITY_SQL = """
            ), page AS (
                SELECT *
                FROM buckets
                ORDER BY item_id, site_id, warehouse_id, location_id NULLS FIRST, location_type NULLS FIRST
                LIMIT :limit OFFSET :offset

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
                FROM page b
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

    private static final String PSP_REQUESTED_CODES_SQL = """
            WITH requested_items AS (
                SELECT id FROM scm_inv_service.item
                WHERE company_id = :companyId AND code IN (:itemCodes)
            ), requested_sites AS (
                SELECT id FROM scm_inv_service.site
                WHERE company_id = :companyId AND code IN (:siteCodes)
            ),
            """;

    // Tính giữ/fallback tại từng bucket trước khi gom lên nhà máy, tránh cộng giữ ledger trùng master.
    // Chi tiết và tổng nhà máy cùng lấy từ rows, tách đơn vị và cùng một snapshot PostgreSQL.
    private static final String PSP_AVAILABILITY_SQL = """
            ), bucket_rows AS (
                SELECT b.item_id, b.site_id, COALESCE(c.unit, h.unit, i.unit) AS unit,
                    {onHand} AS on_hand,
                    COALESCE(c.allocated, a.remaining, 0) AS allocated
                FROM buckets b
                LEFT JOIN current_stock c
                    ON c.item_id = b.item_id AND c.site_id = b.site_id AND c.warehouse_id = b.warehouse_id
                    AND c.location_id IS NOT DISTINCT FROM b.location_id
                    AND c.location_type IS NOT DISTINCT FROM b.location_type
                LEFT JOIN history_stock h
                    ON h.item_id = b.item_id AND h.site_id = b.site_id AND h.warehouse_id = b.warehouse_id
                    AND h.location_id IS NOT DISTINCT FROM b.location_id
                    AND h.location_type IS NOT DISTINCT FROM b.location_type
                LEFT JOIN holds a
                    ON a.item_id = b.item_id AND a.site_id = b.site_id AND a.warehouse_id = b.warehouse_id
                    AND a.location_id IS NOT DISTINCT FROM b.location_id
                    AND a.location_type IS NOT DISTINCT FROM b.location_type
                LEFT JOIN scm_inv_service.item i
                    ON i.company_id = :companyId AND i.id = b.item_id
            ), grouped_stock AS (
                SELECT item_id, site_id, unit, SUM(on_hand) AS on_hand, SUM(allocated) AS allocated
                FROM bucket_rows
                GROUP BY item_id, site_id, unit
            ), rows AS (
                SELECT g.item_id AS "itemId", i.code AS "itemCode", i.name AS "itemName",
                    g.site_id AS "siteId", site.code AS "siteCode", site.name AS "siteName", g.unit,
                    g.on_hand AS "onHand", g.allocated, g.on_hand - g.allocated AS available
                FROM grouped_stock g
                LEFT JOIN scm_inv_service.item i
                    ON i.company_id = :companyId AND i.id = g.item_id
                LEFT JOIN scm_inv_service.site site
                    ON site.company_id = :companyId AND site.id = g.site_id
            ), site_totals AS (
                SELECT "siteId", "siteCode", "siteName", unit,
                    SUM("onHand") AS "onHand", SUM(allocated) AS allocated, SUM(available) AS available
                FROM rows
                GROUP BY "siteId", "siteCode", "siteName", unit
            )
            SELECT (SELECT COUNT(*) FROM rows) AS total_elements,
                COALESCE((SELECT jsonb_agg(to_jsonb(r) ORDER BY
                    r."siteCode", r."siteId", r."itemCode", r."itemId", r.unit) FROM rows r), '[]'::jsonb) AS content,
                COALESCE((SELECT jsonb_agg(to_jsonb(t) ORDER BY
                    t."siteCode", t."siteId", t.unit) FROM site_totals t), '[]'::jsonb) AS totals_by_site
            """;
}
