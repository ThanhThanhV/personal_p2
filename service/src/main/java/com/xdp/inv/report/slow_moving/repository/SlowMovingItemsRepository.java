package com.xdp.inv.report.slow_moving.repository;

import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.inv.report.common.ReportNumbers;
import com.xdp.md.sdk.dto.ItemDTO;
import java.util.Map;
import java.util.Set;
import java.util.LinkedHashSet;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

// Chậm luân chuyển: checkpoint trước tháng + replay giao dịch theo hàng+unit; bỏ TRANSFER.
// Nhập tiền nguồn, xuất bình quân đang chạy; ADJ-OUT/GI-RET giữ tiền cố định.
// Ví dụ còn 5 cái; GI/GI-SO hợp lệ gần nhất cách ngày báo cáo 45 ngày, ngưỡng=30: chọn hàng này.
// Nếu cách 20 ngày thì không chọn; chưa từng GI/GI-SO và còn tồn thì chọn với NEVER_ISSUED.
// ADJ-OUT/TRANSFER phát sinh hôm qua không thay mốc GI/GI-SO, nên hàng vẫn có thể chậm 45 ngày.
// Chưa xuất cũng được chọn; sort tiền giảm rồi phân trang; lượng 0 chỉ reset giá, không reset tiền.
@Repository
@RequiredArgsConstructor
public class SlowMovingItemsRepository {

    private static final String ITEM_CONFIGURATION = """
            WITH md_items AS (
                SELECT * FROM jsonb_to_recordset(CAST(:catalog AS jsonb)) AS i(id bigint, unit text, exchanges jsonb)
            ), md_exchanges AS (
                SELECT i.id AS item_id, e.*
                FROM md_items i
                CROSS JOIN LATERAL jsonb_to_recordset(i.exchanges) AS e(
                    id bigint, from_unit text, to_unit text, rate numeric, status integer, modified_date timestamptz
                )
            )
            """;

    private final NamedParameterJdbcTemplate jdbc;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema;

    // Chọn checkpoint closed theo ràng buộc tháng của báo cáo; không thay bằng số dư kho hiện tại.
    public LocalDate latestClosedCheckpoint(Long companyId, LocalDate beforeMonth) {
        String sql =
                "SELECT MAX(month_date) FROM %s.warehouse_monthly_summary ".formatted(schema)
                        + "WHERE company_id=:companyId AND closed=TRUE AND month_date < :beforeMonth";
        return jdbc.queryForObject(
                sql,
                new MapSqlParameterSource()
                        .addValue("companyId", companyId)
                        .addValue("beforeMonth", Date.valueOf(beforeMonth)),
                LocalDate.class);
    }

    public Set<Long> findItemIds(Long companyId, LocalDate checkpointMonth, Instant fromInclusive,
            Instant toExclusive, List<Long> itemIds) {
        return new LinkedHashSet<>(jdbc.queryForList("""
                SELECT s.item_id
                FROM %s.warehouse_monthly_summary s
                WHERE s.company_id = :companyId AND s.month_date = :month AND s.closed = TRUE
                  AND (:allItems OR s.item_id IN (:itemIds))
                  AND s.item_id IS NOT NULL
                UNION
                SELECT t.item_id
                FROM %s.inv_transaction t
                JOIN %s.inv_header h ON h.id = t.inv_header_id AND h.company_id = t.company_id
                WHERE t.company_id = :companyId AND t.status <> 0 AND h.status = 1
                  AND h.trans_date >= :fromInclusive AND h.trans_date < :toExclusive
                  AND h.transaction IN ('GR', 'GR-PO', 'GI', 'GI-SO', 'GI-RET', 'ADJ-IN', 'ADJ-OUT', 'TRANSFER')
                  AND (:allItems OR t.item_id IN (:itemIds))
                  AND t.item_id IS NOT NULL
                """.formatted(schema, schema, schema), filters(companyId, itemIds, List.of())
                .addValue("month", Date.valueOf(checkpointMonth))
                .addValue("fromInclusive", Timestamp.from(fromInclusive))
                .addValue("toExclusive", Timestamp.from(toExclusive)), Long.class));
    }

    // Cộng số dư closed đúng checkpoint theo hàng+unit qua các site/kho; đây là nền trước khi replay phát
    // sinh.
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu công thức báo cáo.
    public List<Checkpoint> checkpoints(
            Long companyId, LocalDate month, List<Long> itemIds, List<String> units) {
        String sql =
                """
                SELECT
                    s.item_id,
                    COALESCE(s.unit, i.unit) AS unit,
                    MAX(i.code) AS item_code,
                    MAX(i.name) AS item_name,
                    MAX(i.pricing_method) AS pricing_method,
                    SUM(COALESCE(s.closing_qty, 0)) AS quantity,
                    SUM(COALESCE(s.closing_amount, 0)) AS amount
                FROM %s.warehouse_monthly_summary s
                JOIN %s.item i ON i.company_id = s.company_id AND i.id = s.item_id
                WHERE s.company_id = :companyId AND s.month_date = :month AND s.closed = TRUE
                    AND (:allItems OR s.item_id IN (:itemIds))
                    AND (:allUnits OR UPPER(COALESCE(s.unit, i.unit)) IN (:units))
                GROUP BY s.item_id, COALESCE(s.unit, i.unit)
                """
                        .formatted(schema, schema);
        return jdbc.query(
                sql,
                filters(companyId, itemIds, units)
                .addValue("month", Date.valueOf(month)),
                (rs, row) ->
                        new Checkpoint(
                                rs.getLong("item_id"),
                                rs.getString("item_code"),
                                rs.getString("item_name"),
                                rs.getString("unit"),
                                rs.getString("pricing_method"),
                                ReportNumbers.decimal(rs.getBigDecimal("quantity")),
                                ReportNumbers.decimal(rs.getBigDecimal("amount"))
                        ));
    }
    */

    public List<Checkpoint> checkpoints(
            Long companyId, LocalDate month, List<Long> itemIds, List<String> units, String catalog, Map<Long, ItemDTO> items) {
        String sql =
                """
                SELECT
                    s.item_id,
                    COALESCE(s.unit, i.unit) AS unit,
                    SUM(COALESCE(s.closing_qty, 0)) AS quantity,
                    SUM(COALESCE(s.closing_amount, 0)) AS amount
                FROM %s.warehouse_monthly_summary s
                JOIN md_items i ON i.id = s.item_id
                WHERE s.company_id = :companyId AND s.month_date = :month AND s.closed = TRUE
                    AND (:allItems OR s.item_id IN (:itemIds))
                    AND (:allUnits OR UPPER(COALESCE(s.unit, i.unit)) IN (:units))
                GROUP BY s.item_id, COALESCE(s.unit, i.unit)
                """
                        .formatted(schema);
        return jdbc.query(
                ITEM_CONFIGURATION + sql,
                filters(companyId, itemIds, units)
                .addValue("month", Date.valueOf(month)).addValue("catalog", catalog),
                (rs, row) ->
                        new Checkpoint(
                                rs.getLong("item_id"),
                                items.get(rs.getLong("item_id")).getCode(),
                                items.get(rs.getLong("item_id")).getName(),
                                rs.getString("unit"),
                                items.get(rs.getLong("item_id")).getPricingMethod(),
                                ReportNumbers.decimal(rs.getBigDecimal("quantity")),
                                ReportNumbers.decimal(rs.getBigDecimal("amount"))
                        ));
    }

    // Đọc phát sinh đã duyệt từ checkpoint tới ngày báo cáo, giữ thứ tự thời gian để service replay bình
    // quân; quy đổi unit chuẩn trước cộng số lượng.
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu công thức báo cáo.
    public List<Movement> movements(
            Long companyId,
            Instant fromInclusive,
            Instant toExclusive,
            List<Long> itemIds,
            List<String> units) {
        String sql =
                """
                SELECT
                    it.id,
                    it.item_id,
                    i.unit AS unit,
                    h.trans_date,
                    ABS(COALESCE(it.quantity, 0)) * CASE
                            WHEN LOWER(COALESCE(it.unit, i.unit)) = LOWER(i.unit) THEN 1
                            WHEN direct_rate.rate > 0 THEN direct_rate.rate
                            WHEN reverse_rate.rate > 0 THEN 1 / reverse_rate.rate
                            ELSE 1 END AS quantity,
                    CASE WHEN ABS(COALESCE(it.quantity, 0)) = 0 THEN 0
                            ELSE ABS(COALESCE(it.total_amount, it.quantity * it.unit_cost, 0)) /
                        (ABS(COALESCE(it.quantity, 0)) * CASE
                                WHEN LOWER(COALESCE(it.unit, i.unit)) = LOWER(i.unit) THEN 1
                                WHEN direct_rate.rate > 0 THEN direct_rate.rate
                                WHEN reverse_rate.rate > 0 THEN 1 / reverse_rate.rate
                                ELSE 1 END) END AS unit_cost,
                    ABS(COALESCE(it.total_amount, it.quantity * it.unit_cost, 0)) AS stored_amount,
                    CASE WHEN h.ref_type = 'DOCUMENT-CANCEL' THEN
                        CASE WHEN h.transaction IN ('GR', 'GR-PO', 'ADJ-IN') THEN 'DECREASE'
                                WHEN h.transaction IN ('GI', 'GI-SO', 'GI-RET', 'ADJ-OUT') THEN 'INCREASE' END
                            ELSE CASE WHEN h.transaction IN ('GR', 'GR-PO', 'ADJ-IN')
                            OR h.trans_type = 'GI-RET' THEN 'INCREASE'
                                ELSE 'DECREASE' END END AS command,
                    h.transaction,
                    h.trans_type,
                    h.ref_type,
                    i.pricing_method,
                    i.code AS item_code,
                    i.name AS item_name
                FROM %s.inv_transaction it
                JOIN %s.inv_header h ON h.company_id = it.company_id AND h.id = it.inv_header_id
                JOIN %s.item i ON i.company_id = it.company_id AND i.id = it.item_id
                LEFT JOIN LATERAL (SELECT e.rate FROM %s.item_exchange e
                    WHERE e.company_id = it.company_id AND e.item_id = it.item_id AND e.status = 1
                        AND LOWER(e.from_unit) = LOWER(it.unit) AND LOWER(e.to_unit) = LOWER(i.unit)
                    ORDER BY e.modified_date DESC NULLS LAST, e.id DESC LIMIT 1) direct_rate ON TRUE
                LEFT JOIN LATERAL (SELECT e.rate FROM %s.item_exchange e
                    WHERE e.company_id = it.company_id AND e.item_id = it.item_id AND e.status = 1
                        AND LOWER(e.from_unit) = LOWER(i.unit) AND LOWER(e.to_unit) = LOWER(it.unit)
                    ORDER BY e.modified_date DESC NULLS LAST, e.id DESC LIMIT 1) reverse_rate ON TRUE
                WHERE it.company_id = :companyId AND it.status <> 0 AND h.status = 1
                    AND h.trans_date >= :fromInclusive AND h.trans_date < :toExclusive
                    AND h.transaction IN ('GR', 'GR-PO', 'GI', 'GI-SO', 'GI-RET', 'ADJ-IN', 'ADJ-OUT', 'TRANSFER')
                    AND (:allItems OR it.item_id IN (:itemIds))
                    AND (:allUnits OR UPPER(i.unit) IN (:units))
                ORDER BY h.trans_date, it.id
                """
                        .formatted(schema, schema, schema, schema, schema);
        return jdbc.query(
                sql,
                filters(companyId, itemIds, units)
                        .addValue("fromInclusive", Timestamp.from(fromInclusive))
                        .addValue("toExclusive", Timestamp.from(toExclusive)),
                (rs, row) ->
                        new Movement(
                                rs.getLong("id"),
                                rs.getLong("item_id"),
                                rs.getString("unit"),
                                rs.getTimestamp("trans_date").toInstant(),
                                ReportNumbers.decimal(rs.getBigDecimal("quantity")),
                                ReportNumbers.decimal(rs.getBigDecimal("unit_cost")),
                                ReportNumbers.decimal(rs.getBigDecimal("stored_amount")),
                                rs.getString("command"),
                                rs.getString("transaction"),
                                rs.getString("trans_type"),
                                rs.getString("ref_type"),
                                rs.getString("pricing_method"),
                                rs.getString("item_code"),
                                rs.getString("item_name")
                        ));
    }
    */

    public List<Movement> movements(
            Long companyId,
            Instant fromInclusive,
            Instant toExclusive,
            List<Long> itemIds,
            List<String> units, String catalog, Map<Long, ItemDTO> items) {
        String sql =
                """
                SELECT
                    it.id,
                    it.item_id,
                    i.unit AS unit,
                    h.trans_date,
                    ABS(COALESCE(it.quantity, 0)) * CASE
                            WHEN LOWER(COALESCE(it.unit, i.unit)) = LOWER(i.unit) THEN 1
                            WHEN direct_rate.rate > 0 THEN direct_rate.rate
                            WHEN reverse_rate.rate > 0 THEN 1 / reverse_rate.rate
                            ELSE 1 END AS quantity,
                    CASE WHEN ABS(COALESCE(it.quantity, 0)) = 0 THEN 0
                            ELSE ABS(COALESCE(it.total_amount, it.quantity * it.unit_cost, 0)) /
                        (ABS(COALESCE(it.quantity, 0)) * CASE
                                WHEN LOWER(COALESCE(it.unit, i.unit)) = LOWER(i.unit) THEN 1
                                WHEN direct_rate.rate > 0 THEN direct_rate.rate
                                WHEN reverse_rate.rate > 0 THEN 1 / reverse_rate.rate
                                ELSE 1 END) END AS unit_cost,
                    ABS(COALESCE(it.total_amount, it.quantity * it.unit_cost, 0)) AS stored_amount,
                    CASE WHEN h.ref_type = 'DOCUMENT-CANCEL' THEN
                        CASE WHEN h.transaction IN ('GR', 'GR-PO', 'ADJ-IN') THEN 'DECREASE'
                                WHEN h.transaction IN ('GI', 'GI-SO', 'GI-RET', 'ADJ-OUT') THEN 'INCREASE' END
                            ELSE CASE WHEN h.transaction IN ('GR', 'GR-PO', 'ADJ-IN')
                            OR h.trans_type = 'GI-RET' THEN 'INCREASE'
                                ELSE 'DECREASE' END END AS command,
                    h.transaction,
                    h.trans_type,
                    h.ref_type
                FROM %s.inv_transaction it
                JOIN %s.inv_header h ON h.company_id = it.company_id AND h.id = it.inv_header_id
                JOIN md_items i ON i.id = it.item_id
                LEFT JOIN LATERAL (SELECT e.rate FROM md_exchanges e
                    WHERE e.item_id = it.item_id AND e.status = 1
                        AND LOWER(e.from_unit) = LOWER(it.unit) AND LOWER(e.to_unit) = LOWER(i.unit)
                    ORDER BY e.modified_date DESC NULLS LAST, e.id DESC LIMIT 1) direct_rate ON TRUE
                LEFT JOIN LATERAL (SELECT e.rate FROM md_exchanges e
                    WHERE e.item_id = it.item_id AND e.status = 1
                        AND LOWER(e.from_unit) = LOWER(i.unit) AND LOWER(e.to_unit) = LOWER(it.unit)
                    ORDER BY e.modified_date DESC NULLS LAST, e.id DESC LIMIT 1) reverse_rate ON TRUE
                WHERE it.company_id = :companyId AND it.status <> 0 AND h.status = 1
                    AND h.trans_date >= :fromInclusive AND h.trans_date < :toExclusive
                    AND h.transaction IN ('GR', 'GR-PO', 'GI', 'GI-SO', 'GI-RET', 'ADJ-IN', 'ADJ-OUT', 'TRANSFER')
                    AND (:allItems OR it.item_id IN (:itemIds))
                    AND (:allUnits OR UPPER(i.unit) IN (:units))
                ORDER BY h.trans_date, it.id
                """
                        .formatted(schema, schema);
        return jdbc.query(
                ITEM_CONFIGURATION + sql,
                filters(companyId, itemIds, units)
                        .addValue("fromInclusive", Timestamp.from(fromInclusive))
                        .addValue("toExclusive", Timestamp.from(toExclusive)).addValue("catalog", catalog),
                (rs, row) ->
                        new Movement(
                                rs.getLong("id"),
                                rs.getLong("item_id"),
                                rs.getString("unit"),
                                rs.getTimestamp("trans_date").toInstant(),
                                ReportNumbers.decimal(rs.getBigDecimal("quantity")),
                                ReportNumbers.decimal(rs.getBigDecimal("unit_cost")),
                                ReportNumbers.decimal(rs.getBigDecimal("stored_amount")),
                                rs.getString("command"),
                                rs.getString("transaction"),
                                rs.getString("trans_type"),
                                rs.getString("ref_type"),
                                items.get(rs.getLong("item_id")).getPricingMethod(),
                                items.get(rs.getLong("item_id")).getCode(),
                                items.get(rs.getLong("item_id")).getName()
                        ));
    }

    // Tra lần xuất GI/GI-SO cuối tính tới ngày báo cáo, loại giao dịch hủy và bản gốc đã có chứng từ hủy;
    // không dùng ADJ-OUT/TRANSFER làm mốc chậm luân chuyển.
    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu công thức báo cáo.
    public List<LastOutbound> lastOutbounds(
            Long companyId, Instant toExclusive, List<Long> itemIds) {
        if (itemIds.isEmpty()) return List.of();
        String sql =
                """
                SELECT
                    it.item_id,
                    i.unit AS unit,
                    MAX(h.trans_date) AS last_outbound
                FROM %s.inv_transaction it
                JOIN %s.inv_header h ON h.company_id = it.company_id AND h.id = it.inv_header_id
                JOIN %s.item i ON i.company_id = it.company_id AND i.id = it.item_id
                WHERE it.company_id = :companyId AND it.status <> 0 AND h.status = 1
                    AND h.transaction IN ('GI', 'GI-SO') AND UPPER(COALESCE(h.trans_type, '')) <> 'GI-RET'
                    AND COALESCE(h.ref_type, '') <> 'DOCUMENT-CANCEL'
                    AND h.trans_date < :toExclusive AND it.item_id IN (:itemIds)
                    AND NOT EXISTS (SELECT 1 FROM %s.inv_header c WHERE c.company_id = h.company_id
                        AND c.status = 1 AND c.ref_type = 'DOCUMENT-CANCEL' AND c.ref_code = h.code
                        AND c.trans_date < :toExclusive)
                GROUP BY it.item_id, i.unit
                """
                        .formatted(schema, schema, schema, schema);
        return jdbc.query(
                sql,
                new MapSqlParameterSource()
                        .addValue("companyId", companyId)
                        .addValue("toExclusive", Timestamp.from(toExclusive))
                        .addValue("itemIds", itemIds),
                (rs, row) ->
                        new LastOutbound(
                                rs.getLong("item_id"),
                                rs.getString("unit"),
                                rs.getTimestamp("last_outbound").toInstant()));
    }
    */

    public List<LastOutbound> lastOutbounds(
            Long companyId, Instant toExclusive, List<Long> itemIds, String catalog) {
        if (itemIds.isEmpty()) return List.of();
        String sql =
                """
                SELECT
                    it.item_id,
                    i.unit AS unit,
                    MAX(h.trans_date) AS last_outbound
                FROM %s.inv_transaction it
                JOIN %s.inv_header h ON h.company_id = it.company_id AND h.id = it.inv_header_id
                JOIN md_items i ON i.id = it.item_id
                WHERE it.company_id = :companyId AND it.status <> 0 AND h.status = 1
                    AND h.transaction IN ('GI', 'GI-SO') AND UPPER(COALESCE(h.trans_type, '')) <> 'GI-RET'
                    AND COALESCE(h.ref_type, '') <> 'DOCUMENT-CANCEL'
                    AND h.trans_date < :toExclusive AND it.item_id IN (:itemIds)
                    AND NOT EXISTS (SELECT 1 FROM %s.inv_header c WHERE c.company_id = h.company_id
                        AND c.status = 1 AND c.ref_type = 'DOCUMENT-CANCEL' AND c.ref_code = h.code
                        AND c.trans_date < :toExclusive)
                GROUP BY it.item_id, i.unit
                """
                        .formatted(schema, schema, schema);
        return jdbc.query(
                ITEM_CONFIGURATION + sql,
                new MapSqlParameterSource()
                        .addValue("companyId", companyId)
                        .addValue("toExclusive", Timestamp.from(toExclusive))
                        .addValue("itemIds", itemIds).addValue("catalog", catalog),
                (rs, row) ->
                        new LastOutbound(
                                rs.getLong("item_id"),
                                rs.getString("unit"),
                                rs.getTimestamp("last_outbound").toInstant()));
    }

    private MapSqlParameterSource filters(Long companyId, List<Long> itemIds, List<String> units) {
        List<Long> normalizedItems = ReportFilterUtils.ids(itemIds);
        List<String> normalizedUnits = ReportFilterUtils.upperText(units);
        boolean allUnits =
                units == null || units.isEmpty() || normalizedUnits == ReportFilterUtils.ALL_TEXT;
        return new MapSqlParameterSource()
                .addValue("companyId", companyId)
                .addValue("allItems", itemIds == null || itemIds.isEmpty())
                .addValue("itemIds", normalizedItems)
                .addValue("allUnits", allUnits)
                .addValue("units", allUnits ? ReportFilterUtils.ALL_TEXT : normalizedUnits);
    }

    public record Checkpoint(
            Long itemId,

            String itemCode,

            String itemName,

            String unit,

            String pricingMethod,

            BigDecimal quantity,

            BigDecimal amount
    ) {}

    public record Movement(
            Long id,

            Long itemId,

            String unit,

            Instant date,

            BigDecimal quantity,

            BigDecimal unitCost,

            BigDecimal storedAmount,

            String command,

            String transaction,

            String transType,

            String refType,

            String pricingMethod,

            String itemCode,

            String itemName
    ) {}

    public record LastOutbound(
            Long itemId,

            String unit,

            Instant date
    ) {}
}
