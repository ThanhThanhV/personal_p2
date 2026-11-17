package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.request.AuditAdjustmentOptionsRequest;
import com.xdp.inv.dto.response.AuditAdjustmentHeaderOption;
import com.xdp.inv.dto.response.AuditAdjustmentTransactionOption;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.Array;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.StringJoiner;

/** Loc han muc trong DB truoc COUNT/OFFSET, khong loc lai sau khi da phan trang. */
@Repository
@RequiredArgsConstructor
public class AuditAdjustmentOptionsCustomRepo {
    private final NamedParameterJdbcTemplate jdbc;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    /** Giai đoạn 2: nguồn chọn kiểm kê có join danh mục cũ.
    private static final String SOURCE = """
            SELECT a.id AS audit_id, a.code AS audit_code, a.name AS audit_name, a.period,
                   a.location_id AS audit_location_id, al.code AS audit_location_code, al.name AS audit_location_name,
                   d.id AS ref_id, i.id AS item_id, i.code AS item_code, i.name AS item_name,
                   l.id AS lot_id, l.code AS lot_code, l.site_id, l.warehouse_id, l.location_id,
                   site.code AS site_code, site.name AS site_name,
                   warehouse.code AS warehouse_code, warehouse.name AS warehouse_name,
                   ll.code AS location_code, ll.name AS location_name,
                   d.unit, d.unit_cost, d.discrepancy
            FROM {schema}.inv_audit a
            JOIN {schema}.inv_audit_detail d ON d.audit_id = a.id AND d.company_id = a.company_id
            JOIN {schema}.item i ON i.id = d.item_id AND i.company_id = d.company_id
            JOIN {schema}.lot_master l ON l.id = d.lot_id AND l.company_id = d.company_id
            LEFT JOIN {schema}.site site ON site.id = l.site_id AND site.company_id = l.company_id
            LEFT JOIN {schema}.warehouse warehouse ON warehouse.id = l.warehouse_id
                AND warehouse.company_id = l.company_id AND warehouse.site_id = l.site_id
            LEFT JOIN {schema}.warehouse_location al ON al.id = a.location_id
                AND al.company_id = a.company_id AND al.warehouse_id = a.warehouse_id
            LEFT JOIN {schema}.warehouse_location ll ON ll.id = l.location_id
                AND ll.company_id = l.company_id AND ll.warehouse_id = l.warehouse_id
            WHERE a.company_id = :companyId AND a.status = 1
              AND (d.status IS NULL OR d.status <> 0)
              AND d.unit IS NOT NULL AND TRIM(d.unit) <> '' AND d.unit_cost >= 0
              AND l.item_id = d.item_id AND l.site_id = a.site_id AND l.warehouse_id = a.warehouse_id
              AND (a.location_id IS NULL OR l.location_id = a.location_id)
              AND ((:direction = 'ADJ-IN' AND d.discrepancy > 0)
                OR (:direction = 'ADJ-OUT' AND d.discrepancy < 0))
            """;

    */

    private static final String SOURCE = """
            SELECT a.id AS audit_id, a.code AS audit_code, a.name AS audit_name, a.period,
                   a.location_id AS audit_location_id,
                   d.id AS ref_id, d.item_id,
                   l.id AS lot_id, l.code AS lot_code, l.site_id, l.warehouse_id, l.location_id,
                   d.unit, d.unit_cost, d.discrepancy
            FROM {schema}.inv_audit a
            JOIN {schema}.inv_audit_detail d ON d.audit_id = a.id AND d.company_id = a.company_id
            JOIN {schema}.lot_master l ON l.id = d.lot_id AND l.company_id = d.company_id
            WHERE a.company_id = :companyId AND a.status = 1
              AND (d.status IS NULL OR d.status <> 0)
              AND d.unit IS NOT NULL AND TRIM(d.unit) <> '' AND d.unit_cost >= 0
              AND l.item_id = d.item_id AND l.site_id = a.site_id AND l.warehouse_id = a.warehouse_id
              AND (a.location_id IS NULL OR l.location_id = a.location_id)
              AND ((:direction = 'ADJ-IN' AND d.discrepancy > 0)
                OR (:direction = 'ADJ-OUT' AND d.discrepancy < 0))
            """;

    /** ID ứng viên để service lấy MD theo batch và resolve mã trước COUNT/OFFSET. */
    public List<Object[]> findDimensions(RequestContext context, AuditAdjustmentOptionsRequest request) {
        Query query = source(context, request);
        return jdbc.query(schema("SELECT DISTINCT item_id, site_id, warehouse_id, location_id, audit_location_id FROM ("
                        + query.sql + ") candidates"), query.parameters,
                (rs, index) -> new Object[]{
                        rs.getObject("item_id", Long.class),
                        rs.getObject("site_id", Long.class),
                        rs.getObject("warehouse_id", Long.class),
                        rs.getObject("location_id", Long.class),
                        rs.getObject("audit_location_id", Long.class)
                });
    }

    private static final String ACTIVE_USAGE = """
              AND (t.ref_type = 'AUDIT' OR (t.ref_type IS NULL AND h.type = 'AUDIT'))
              AND h.transaction IN ('ADJ-IN', 'ADJ-OUT') AND h.status IN (1, 2, 5, 6)
              AND (t.status IS NULL OR t.status <> 0)
              AND (h.ref_type IS NULL OR h.ref_type <> 'DOCUMENT-CANCEL')
            """;

    /** Chi lay usage can quy doi hoac tham chieu hong; luong moi da chuan hoa khong can tai len Java. */
    public List<NonCanonicalUsage> findNonCanonicalUsage(RequestContext context, AuditAdjustmentOptionsRequest request) {
        Query query = source(context, request);
        String sql = "WITH source AS (" + query.sql + """
                ), selected_audits AS (SELECT DISTINCT audit_id, audit_code FROM source)
                SELECT DISTINCT t.id, t.ref_id, t.unit, t.quantity, h.code AS document_code, a.audit_code
                FROM {schema}.inv_transaction t
                JOIN {schema}.inv_header h ON h.id = t.inv_header_id AND h.company_id = t.company_id
                LEFT JOIN {schema}.inv_audit_detail d ON d.id = t.ref_id AND d.company_id = t.company_id
                LEFT JOIN {schema}.lot_master l ON l.id = t.lot_id AND l.company_id = t.company_id
                JOIN selected_audits a ON (a.audit_id = d.audit_id OR (d.id IS NULL AND (
                    (t.ref_type = 'AUDIT' AND t.ref_header_code = a.audit_code)
                    OR (t.ref_type IS NULL AND h.type = 'AUDIT'
                        AND (h.ref_code = a.audit_code OR t.ref_header_code = a.audit_code)))))
                WHERE t.company_id = :companyId
                """ + ACTIVE_USAGE + """
                  AND (d.id IS NULL OR l.id IS NULL OR t.item_id IS DISTINCT FROM d.item_id
                       OR t.lot_id IS DISTINCT FROM d.lot_id OR t.quantity IS NULL OR t.quantity <= 0
                       OR (t.unit IS NOT NULL AND t.unit IS DISTINCT FROM d.unit))
                ORDER BY t.id
                """;
        return jdbc.query(schema(sql), query.parameters, (rs, index) -> new NonCanonicalUsage(
                rs.getLong("id"),
                rs.getObject("ref_id", Long.class),
                rs.getString("unit"),
                rs.getBigDecimal("quantity"),
                rs.getString("document_code"),
                rs.getString("audit_code")
        ));
    }

    /** Giai đoạn 2: trả nhãn danh mục trực tiếp từ SQL cũ.
    public Page<AuditAdjustmentHeaderOption> findHeaders(RequestContext context, AuditAdjustmentOptionsRequest request,
                                                       Pageable pageable, Map<Long, BigDecimal> quantities) {
        Query query = eligible(context, request, quantities);
        String grouped = """
                SELECT audit_id, audit_code, audit_name, period, site_id, warehouse_id,
                       audit_location_id, audit_location_code, audit_location_name,
                       COUNT(*) AS eligible_detail_count
                FROM eligible
                GROUP BY audit_id, audit_code, audit_name, period, site_id, warehouse_id,
                         audit_location_id, audit_location_code, audit_location_name
                """;
        long total = jdbc.queryForObject(schema(query.sql + " SELECT COUNT(*) FROM (" + grouped + ") headers"),
                query.parameters, Long.class);
        query.parameters.addValue("size", pageable.getPageSize()).addValue("offset", pageable.getOffset());
        List<AuditAdjustmentHeaderOption> content = jdbc.query(schema(query.sql + grouped
                        + " ORDER BY audit_id LIMIT :size OFFSET :offset"), query.parameters,
                (rs, index) -> new AuditAdjustmentHeaderOption(rs.getLong("audit_id"), rs.getString("audit_code"),
                        rs.getString("audit_name"), rs.getString("period"), rs.getLong("site_id"),
                        rs.getLong("warehouse_id"), rs.getObject("audit_location_id", Long.class),
                        rs.getString("audit_location_code"), rs.getString("audit_location_name"),
                        rs.getInt("eligible_detail_count")));
        return new PageImpl<>(content, pageable, total);
    }

    */

    public Page<AuditAdjustmentHeaderOption> findHeaders(RequestContext context, AuditAdjustmentOptionsRequest request,
                                                       Pageable pageable, Map<Long, BigDecimal> quantities) {
        Query query = eligible(context, request, quantities);
        String grouped = """
                SELECT audit_id, audit_code, audit_name, period, site_id, warehouse_id,
                       audit_location_id,
                       COUNT(*) AS eligible_detail_count
                FROM eligible
                GROUP BY audit_id, audit_code, audit_name, period, site_id, warehouse_id,
                         audit_location_id
                """;
        long total = jdbc.queryForObject(schema(query.sql + " SELECT COUNT(*) FROM (" + grouped + ") headers"),
                query.parameters, Long.class);
        query.parameters.addValue("size", pageable.getPageSize()).addValue("offset", pageable.getOffset());
        List<AuditAdjustmentHeaderOption> content = jdbc.query(schema(query.sql + grouped
                        + " ORDER BY audit_id LIMIT :size OFFSET :offset"), query.parameters,
                (rs, index) -> new AuditAdjustmentHeaderOption(
                        rs.getLong("audit_id"),
                        rs.getString("audit_code"),
                        rs.getString("audit_name"),
                        rs.getString("period"),
                        rs.getLong("site_id"),
                        rs.getLong("warehouse_id"),
                        rs.getObject("audit_location_id", Long.class),
                        rs.getInt("eligible_detail_count")
                ));
        return new PageImpl<>(content, pageable, total);
    }

    public List<AuditAdjustmentTransactionOption> findDetails(RequestContext context, AuditAdjustmentOptionsRequest request,
                                                              Map<Long, BigDecimal> quantities) {
        Query query = eligible(context, request, quantities);
        // Mot lan chon nhieu phieu phai tra du dong con kha dung; khong cat trang chi tiet.
        return jdbc.query(schema(query.sql + " SELECT * FROM eligible ORDER BY ref_id"),
                query.parameters, this::mapDetail);
    }

    private Query eligible(RequestContext context, AuditAdjustmentOptionsRequest request, Map<Long, BigDecimal> quantities) {
        Query source = source(context, request);
        StringJoiner overrides = new StringJoiner(" UNION ALL ");
        int index = 0;
        // Chi sinh ten bind theo index noi bo; khong noi gia tri input vao SQL.
        for (Map.Entry<Long, BigDecimal> entry : quantities.entrySet()) {
            overrides.add("SELECT CAST(:usageId" + index + " AS BIGINT) AS id, CAST(:usageQty" + index
                    + " AS NUMERIC(38,6)) AS quantity");
            source.parameters.addValue("usageId" + index, entry.getKey()).addValue("usageQty" + index, entry.getValue());
            index++;
        }
        String overrideSql = quantities.isEmpty()
                ? "SELECT CAST(NULL AS BIGINT) AS id, CAST(NULL AS NUMERIC(38,6)) AS quantity WHERE FALSE"
                : overrides.toString();
        String sql = "WITH source AS (" + source.sql + "), overrides AS (" + overrideSql + """
                ), usage_quantity AS (
                    SELECT s.ref_id, h.status, h.code AS document_code,
                           CASE WHEN o.id IS NOT NULL THEN o.quantity ELSE t.quantity END AS quantity
                    FROM source s
                    JOIN {schema}.inv_transaction t ON t.ref_id = s.ref_id AND t.company_id = :companyId
                    JOIN {schema}.inv_header h ON h.id = t.inv_header_id AND h.company_id = t.company_id
                    LEFT JOIN overrides o ON o.id = t.id
                    WHERE t.company_id = :companyId
                """ + ACTIVE_USAGE + """
                ), usage AS (
                    SELECT ref_id,
                           SUM(CASE WHEN status = 1 THEN quantity ELSE 0 END) AS approved_quantity,
                           SUM(CASE WHEN status = 2 THEN quantity ELSE 0 END) AS pending_quantity,
                           SUM(CASE WHEN status IN (5, 6) THEN quantity ELSE 0 END) AS draft_quantity,
                           ARRAY_AGG(DISTINCT document_code) AS used_document_codes
                    FROM usage_quantity GROUP BY ref_id
                ), balances AS (
                    SELECT s.*, COALESCE(u.approved_quantity, 0) AS approved_quantity,
                           COALESCE(u.pending_quantity, 0) AS pending_quantity,
                           COALESCE(u.draft_quantity, 0) AS draft_quantity, u.used_document_codes,
                           ABS(s.discrepancy) - COALESCE(u.approved_quantity, 0)
                               - COALESCE(u.pending_quantity, 0) - COALESCE(u.draft_quantity, 0) AS remaining_quantity
                    FROM source s LEFT JOIN usage u ON u.ref_id = s.ref_id
                ), eligible AS (SELECT * FROM balances WHERE remaining_quantity > 0)
                """;
        return new Query(sql, source.parameters);
    }

    /** Giai đoạn 2: bộ lọc mã tham chiếu alias danh mục cũ.
    private Query source(RequestContext context, AuditAdjustmentOptionsRequest request) {
        StringBuilder sql = new StringBuilder(SOURCE);
        MapSqlParameterSource parameters = new MapSqlParameterSource("companyId", context.getCompanyId())
                .addValue("direction", request.getDirection());
        appendText(sql, parameters, "auditCode", "a.code", request.getAuditCode());

        if (request.getAuditCodes() != null && !request.getAuditCodes().isEmpty()) {
            sql.append(" AND a.code IN (:auditCodes)"); parameters.addValue("auditCodes", request.getAuditCodes());
        }
        appendSelection(sql, parameters, "site", "l.site_id", "site.code",
                request.getSiteId(), request.getSiteIds(), request.getSiteCode(), request.getSiteCodes(), false);
        appendSelection(sql, parameters, "warehouse", "l.warehouse_id", "warehouse.code",
                request.getWarehouseId(), request.getWarehouseIds(), request.getWarehouseCode(), request.getWarehouseCodes(), false);
        appendSelection(sql, parameters, "location", "l.location_id", "ll.code",
                request.getLocationId(), request.getLocationIds(), request.getLocationCode(), request.getLocationCodes(), false);
        appendSelection(sql, parameters, "item", "i.id", "i.code",
                request.getItemId(), request.getItemIds(), request.getItemCode(), request.getItemCodes(), true);
        appendSelection(sql, parameters, "lot", "l.id", "l.code",
                request.getLotId(), request.getLotIds(), request.getLotCode(), request.getLotCodes(), true);
        return new Query(sql.toString(), parameters);
    }

    */

    private Query source(RequestContext context, AuditAdjustmentOptionsRequest request) {
        StringBuilder sql = new StringBuilder(SOURCE);
        MapSqlParameterSource parameters = new MapSqlParameterSource("companyId", context.getCompanyId())
                .addValue("direction", request.getDirection());
        appendText(sql, parameters, "auditCode", "a.code", request.getAuditCode());

        if (request.getAuditCodes() != null && !request.getAuditCodes().isEmpty()) {
            sql.append(" AND a.code IN (:auditCodes)"); parameters.addValue("auditCodes", request.getAuditCodes());
        }
        appendIds(sql, parameters, "site", "l.site_id", request.getSiteId(), request.getSiteIds());
        appendIds(sql, parameters, "warehouse", "l.warehouse_id", request.getWarehouseId(), request.getWarehouseIds());
        appendIds(sql, parameters, "location", "l.location_id", request.getLocationId(), request.getLocationIds());
        appendIds(sql, parameters, "item", "d.item_id", request.getItemId(), request.getItemIds());
        appendSelection(sql, parameters, "lot", "l.id", "l.code",
                request.getLotId(), request.getLotIds(), request.getLotCode(), request.getLotCodes(), true);
        return new Query(sql.toString(), parameters);
    }

    private void appendIds(StringBuilder sql, MapSqlParameterSource parameters, String field,
            String column, Long id, Set<Long> ids) {
        Set<Long> selected = new LinkedHashSet<>();
        if (ids != null) {
            selected.addAll(ids);
        }
        if (id != null) {
            selected.add(id);
        }
        if (!selected.isEmpty()) {
            sql.append(" AND ").append(column).append(" IN (:").append(field).append("Ids)");
            parameters.addValue(field + "Ids", selected);
        }
    }

    /** Trong mot cap: gop ID don/nhieu; co ID thi bo qua ma. Cac cap khac nhau ket hop AND. */
    private void appendSelection(StringBuilder sql, MapSqlParameterSource parameters, String field,
                                 String idColumn, String codeColumn, Long id, Set<Long> ids,
                                 String code, Set<String> codes, boolean partialCode) {
        Set<Long> selectedIds = new LinkedHashSet<>();
        if (ids != null) selectedIds.addAll(ids);
        if (id != null) selectedIds.add(id);
        if (!selectedIds.isEmpty()) {
            sql.append(" AND ").append(idColumn).append(" IN (:").append(field).append("Ids)");
            parameters.addValue(field + "Ids", selectedIds);
            return;
        }
        if (codes != null && !codes.isEmpty()) {
            Set<String> selectedCodes = new LinkedHashSet<>();
            codes.forEach(value -> selectedCodes.add(value.trim().toUpperCase(Locale.ROOT)));
            if (!selectedCodes.contains("#")) {
                sql.append(" AND ").append(codeColumn).append(" IN (:").append(field).append("Codes)");
                parameters.addValue(field + "Codes", selectedCodes);
            }
            return;
        }
        if (code != null && !code.isBlank() && !"#".equals(code.trim())) {
            if (partialCode) appendText(sql, parameters, field + "Code", codeColumn, code);
            else {
                sql.append(" AND ").append(codeColumn).append(" = :").append(field).append("Code");
                parameters.addValue(field + "Code", code.trim().toUpperCase(Locale.ROOT));
            }
        }
    }

    private void appendText(StringBuilder sql, MapSqlParameterSource parameters, String name, String column, String value) {
        if (value != null && !value.isBlank()) {
            sql.append(" AND POSITION(:").append(name).append(" IN ").append(column).append(") > 0");
            parameters.addValue(name, value);
        }
    }

    /** Giai đoạn 2: mapper đọc nhãn từ các join cũ.
    private AuditAdjustmentTransactionOption mapDetail(ResultSet rs, int row) throws SQLException {
        Set<String> documents = new LinkedHashSet<>();
        var array = rs.getArray("used_document_codes");
        if (array != null) {
            try { for (Object value : (Object[]) array.getArray()) documents.add(value.toString()); }
            finally { array.free(); }
        }
        // Chi tiet kiem ke chua co ma code; khong gan ma header vao refCode.
        return new AuditAdjustmentTransactionOption(
                "AUDIT",
                rs.getString("audit_code"),
                null,
                rs.getLong("ref_id"),
                rs.getLong("audit_id"),
                rs.getLong("item_id"),
                rs.getString("item_code"),
                rs.getString("item_name"),
                rs.getLong("lot_id"),
                rs.getString("lot_code"),
                rs.getLong("site_id"),
                rs.getString("site_code"),
                rs.getString("site_name"),
                rs.getLong("warehouse_id"),
                rs.getString("warehouse_code"),
                rs.getString("warehouse_name"),
                rs.getObject("location_id", Long.class),
                rs.getString("location_code"),
                rs.getString("location_name"),
                rs.getString("unit"),
                rs.getBigDecimal("unit_cost"),
                rs.getBigDecimal("discrepancy"),
                rs.getBigDecimal("approved_quantity"),
                rs.getBigDecimal("pending_quantity"),
                rs.getBigDecimal("draft_quantity"),
                rs.getBigDecimal("remaining_quantity"),
                documents
        );
    }

    */

    private AuditAdjustmentTransactionOption mapDetail(ResultSet rs, int row) throws SQLException {
        Set<String> documents = new LinkedHashSet<>();
        Array array = rs.getArray("used_document_codes");
        if (array != null) {
            try {
                for (Object value : (Object[]) array.getArray()) {
                    documents.add(value.toString());
                }
            } finally {
                array.free();
            }
        }
        // Chi tiet kiem ke chua co ma code; khong gan ma header vao refCode.
        return new AuditAdjustmentTransactionOption(
                "AUDIT",
                rs.getString("audit_code"),
                null,
                rs.getLong("ref_id"),
                rs.getLong("audit_id"),
                rs.getLong("item_id"),
                rs.getLong("lot_id"),
                rs.getString("lot_code"),
                rs.getLong("site_id"),
                rs.getLong("warehouse_id"),
                rs.getObject("location_id", Long.class),
                rs.getString("unit"),
                rs.getBigDecimal("unit_cost"),
                rs.getBigDecimal("discrepancy"),
                rs.getBigDecimal("approved_quantity"),
                rs.getBigDecimal("pending_quantity"),
                rs.getBigDecimal("draft_quantity"),
                rs.getBigDecimal("remaining_quantity"),
                documents
        );
    }

    private String schema(String sql) { return sql.replace("{schema}", dbSchema); }

    private record Query(String sql, MapSqlParameterSource parameters) { }
    public record NonCanonicalUsage(Long id, Long detailId, String unit, BigDecimal quantity,
                                    String documentCode, String auditCode) { }
}
