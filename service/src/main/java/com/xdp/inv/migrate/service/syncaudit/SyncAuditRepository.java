package com.xdp.inv.migrate.service.syncaudit;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** SQL chỉ đọc, bind tenant/mảng; chọn mới nhất và phân trang tại DB, không đọc log từng mã. */
@Repository
@RequiredArgsConstructor
public class SyncAuditRepository {

    private final NamedParameterJdbcTemplate jdbc;

    private static final List<String> STATES = List.of("SUCCESS", "APPROVED", "ERROR", "FAILED", "INIT", "UNKNOWN");

    /*
     * Kiểm kê ghi code=ID, một số dữ liệu cũ dùng mã phiếu. Resolve theo tenant rồi gom chung mã nghiệp vụ.
     * UNION có thứ tự ưu tiên ID; DISTINCT ON chống nhân dòng log nếu dữ liệu cũ trùng mã phiếu kiểm kê.
     * Chỉ GR_PO là alias đã biết; không tùy tiện đổi dấu "_" của các loại khác như SYNC_ERP_GL.
     * Mã/từ khóa được resolve về toàn bộ alias trước khi rank để thu hẹp tập đọc mà không mất lượt mới.
     * Ngày/state chỉ lọc sau rank. Payload lỗi và thông tin nặng chỉ đọc cho trang kết quả cuối.
     * Log duyệt dùng transaction (GR/GI...), log sync dùng trans_type. Ghép đúng phiếu cùng tenant để
     * gom về trans_type; giữ raw_type và tách nghiệp vụ độc lập như SYNC_ERP_GL khỏi kết quả duyệt Kho.
     */
    private static final String SOURCE = """
            WITH audit_keys AS (
                SELECT DISTINCT ON (log_code) log_code, code, status
                FROM (
                    SELECT id::text AS log_code, code, status, id, 0 AS priority
                    FROM scm_inv_service.inv_audit WHERE company_id=:cid
                    UNION ALL
                    SELECT code AS log_code, code, status, id, 1 AS priority
                    FROM scm_inv_service.inv_audit WHERE company_id=:cid
                ) candidates
                ORDER BY log_code, priority, id DESC
            ), requested_audits AS (
                SELECT DISTINCT code FROM audit_keys WHERE log_code=ANY(:codes) OR code=ANY(:codes)
            ), keyword_audits AS (
                SELECT DISTINCT code FROM audit_keys
                WHERE POSITION(:keyword IN LOWER(log_code))>0 OR POSITION(:keyword IN LOWER(code))>0
            ), header_keys AS (
                SELECT DISTINCT ON (code) code, transaction, trans_type, status
                FROM scm_inv_service.inv_header
                WHERE company_id=:cid AND NULLIF(BTRIM(trans_type),'') IS NOT NULL
                  AND (:allCodes OR code=ANY(:codes))
                  AND POSITION(:keyword IN LOWER(code))>0
                ORDER BY code,create_date DESC NULLS LAST,id DESC
            ), source AS (
                SELECT l.id AS log_id, l.code AS log_code, COALESCE(a.code,l.code) AS code,
                    l.type AS raw_type,
                    CASE WHEN h.trans_type IS NOT NULL THEN
                            CASE WHEN UPPER(BTRIM(h.trans_type))='GR_PO' THEN 'GR-PO'
                                ELSE UPPER(BTRIM(h.trans_type)) END
                        WHEN UPPER(BTRIM(l.type))='GR_PO' THEN 'GR-PO'
                        ELSE COALESCE(NULLIF(UPPER(BTRIM(l.type)),''),'UNKNOWN') END AS type,
                    l.state AS raw_state,
                    CASE WHEN UPPER(BTRIM(l.state)) IN ('SUCCESS','APPROVED','ERROR','FAILED','INIT')
                        THEN UPPER(BTRIM(l.state)) ELSE 'UNKNOWN' END AS state,
                    l.create_date,
                    COALESCE(a.status,h.status) AS document_status
                FROM scm_inv_service.log_sync_data l
                LEFT JOIN audit_keys a ON UPPER(BTRIM(l.type))='AUDIT' AND a.log_code=l.code
                LEFT JOIN header_keys h ON h.code=l.code AND UPPER(BTRIM(l.type)) IN (
                    UPPER(BTRIM(h.transaction)),UPPER(BTRIM(h.trans_type)),
                    CASE WHEN UPPER(BTRIM(h.trans_type))='GR-PO' THEN 'GR_PO'
                        ELSE UPPER(BTRIM(h.trans_type)) END)
                WHERE l.company_id=:cid
                  AND (:allCodes OR l.code=ANY(:codes)
                    OR (UPPER(BTRIM(l.type))='AUDIT' AND a.code IN (SELECT code FROM requested_audits)))
                  AND (POSITION(:keyword IN LOWER(l.code))>0
                    OR (UPPER(BTRIM(l.type))='AUDIT' AND a.code IN (SELECT code FROM keyword_audits)))
            )
            """;

    private static final String BASE = SOURCE + """
            , ranked AS (
                SELECT source.*,
                    ROW_NUMBER() OVER history_order AS position,
                    COUNT(*) OVER identity_key AS attempt_count,
                    COUNT(*) FILTER (WHERE state IN ('ERROR','FAILED')) OVER identity_key AS error_count,
                    COUNT(*) FILTER (WHERE state IN ('SUCCESS','APPROVED')) OVER identity_key AS success_count
                FROM source WHERE :allTypes OR type=ANY(:types)
                WINDOW identity_key AS (PARTITION BY type,code),
                    history_order AS (PARTITION BY type,code ORDER BY create_date DESC NULLS LAST,log_id DESC)
            ), filtered AS (
                SELECT * FROM ranked
                WHERE %s
                  AND (CAST(:fromDate AS timestamptz) IS NULL OR create_date>=CAST(:fromDate AS timestamptz))
                  AND (CAST(:toDate AS timestamptz) IS NULL OR create_date<CAST(:toDate AS timestamptz))
            ), stats AS (
                SELECT COUNT(*) FILTER (WHERE :allStates OR state=ANY(:states)) AS total_elements,
                    COUNT(*) FILTER (WHERE state='SUCCESS') AS count_success,
                    COUNT(*) FILTER (WHERE state='APPROVED') AS count_approved,
                    COUNT(*) FILTER (WHERE state='ERROR') AS count_error,
                    COUNT(*) FILTER (WHERE state='FAILED') AS count_failed,
                    COUNT(*) FILTER (WHERE state='INIT') AS count_init,
                    COUNT(*) FILTER (WHERE state='UNKNOWN') AS count_unknown
                FROM filtered
            ), page_rows AS (
                SELECT *, position=1 AS is_latest FROM filtered
                WHERE :allStates OR state=ANY(:states)
                ORDER BY create_date DESC NULLS LAST,log_id DESC
                LIMIT :limit OFFSET :offset
            )
            SELECT stats.*, page_rows.*, detail.method, detail.start_date, detail.end_date, detail.time_sync,
                CASE WHEN page_rows.state IN ('ERROR','FAILED')
                    THEN LEFT(detail.message_error,4001) END AS message_error
            FROM stats LEFT JOIN page_rows ON TRUE
            LEFT JOIN scm_inv_service.log_sync_data detail ON detail.company_id=:cid AND detail.id=page_rows.log_id
            ORDER BY page_rows.create_date DESC NULLS LAST,page_rows.log_id DESC
            """;

    public Map<String, Object> search(Map<String, Object> params, boolean history) {
        // Một statement trả cả metadata và trang: count/summary/content dùng chung snapshot, kể cả trang rỗng.
        List<Map<String, Object>> rows;
        try {
            rows = jdbc.queryForList(BASE.formatted(history ? "TRUE" : "position=1"), params);
        } catch (DataAccessException failure) {
            throw SyncAuditMessages.readFailure("SCM INV, dữ liệu log đồng bộ của công ty "
                    + params.get("cid"), failure);
        }
        Map<String, Object> metadata = rows.getFirst();
        long total = ((Number) metadata.get("total_elements")).longValue();
        int size = ((Number) params.get("limit")).intValue();
        Map<String, Long> summary = new LinkedHashMap<>();
        for (String state : STATES) {
            summary.put(state, ((Number) metadata.get("count_" + state.toLowerCase(Locale.ROOT))).longValue());
        }
        List<Map<String, Object>> content = new ArrayList<>();
        for (Map<String, Object> source : rows) {
            if (source.get("log_id") == null) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            for (String field : List.of("log_id", "log_code", "code", "type", "raw_type", "raw_state", "state",
                    "method", "create_date", "start_date", "end_date", "time_sync", "document_status",
                    "attempt_count", "error_count", "success_count", "is_latest")) {
                row.put(field, source.get(field));
            }
            row.put("message_error", SyncAuditMessages.safeError((String) source.get("message_error")));
            content.add(row);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", content);
        result.put("summary", summary);
        result.put("page", ((Number) params.get("offset")).longValue() / size);
        result.put("size", size);
        result.put("totalElements", total);
        result.put("totalPages", (total + size - 1) / size);
        return result;
    }

    public Map<String, Object> types(Map<String, Object> params) {
        // Danh mục lấy theo log thực tế để loại mới không cần sửa enum hay truy cập DB bằng tay.
        try {
            List<Map<String, Object>> rows = jdbc.queryForList(SOURCE + """
                    , grouped AS (
                        SELECT type,COUNT(*) AS attempt_count,MAX(create_date) AS latest_create_date
                        FROM source GROUP BY type
                    ), stats AS (
                        SELECT COUNT(*) AS total_elements FROM grouped
                    ), page_rows AS (
                        SELECT * FROM grouped ORDER BY type LIMIT :limit OFFSET :offset
                    )
                    SELECT stats.*,page_rows.* FROM stats LEFT JOIN page_rows ON TRUE ORDER BY page_rows.type
                    """, params);
            long total = ((Number) rows.getFirst().get("total_elements")).longValue();
            int size = ((Number) params.get("limit")).intValue();
            List<Map<String, Object>> content = new ArrayList<>();
            for (Map<String, Object> row : rows) {
                if (row.get("type") != null) {
                    Map<String, Object> type = new LinkedHashMap<>(row);
                    type.remove("total_elements");
                    content.add(type);
                }
            }
            return Map.of("content", content, "totalElements", total, "totalPages", (total + size - 1) / size,
                    "page", ((Number) params.get("offset")).longValue() / size, "size", size);
        } catch (DataAccessException failure) {
            throw SyncAuditMessages.readFailure("SCM INV, danh mục loại log của công ty "
                    + params.get("cid"), failure);
        }
    }
}
