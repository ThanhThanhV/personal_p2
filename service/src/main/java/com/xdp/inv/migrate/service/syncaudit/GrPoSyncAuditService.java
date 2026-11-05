package com.xdp.inv.migrate.service.syncaudit;

import com.xdp.inv.migrate.dto.syncaudit.GrPoSyncAuditRequest;
import com.xdp.inv.migrate.service.grpo.GrPoMigrationReferenceSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.Application;
import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.STATUS_APPROVED;
import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.STATUS_INACTIVE;
import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;

/** Đối chiếu nguồn PO qua SDK với receipt và log INV; chỉ đọc, không sửa marker hoặc retry. */
@Service
@RequiredArgsConstructor
public class GrPoSyncAuditService {
    static final String NOT_IN_INV = "NOT_IN_INV";
    static final String SYNC_ERROR = "SYNC_ERROR";
    static final String SYNCED = "SYNCED";
    static final String SYNC_PENDING = "SYNC_PENDING";
    private static final Set<String> VALID_STATES = Set.of(NOT_IN_INV, SYNC_ERROR, SYNCED, SYNC_PENDING);

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final GrPoMigrationReferenceSupport referenceSupport;

    public Map<String, Object> search(RequestContext context, GrPoSyncAuditRequest request) {
        SyncAuditFilters.requireCompany(context.getCompanyId());
        GrPoSyncAuditRequest filter = request == null ? new GrPoSyncAuditRequest() : request;
        List<String> requestedCodes = SyncAuditFilters.codes(filter.getCodes(), false);
        int page = filter.getPage() == null ? 0 : Math.max(0, filter.getPage());
        int size = filter.getSize() == null ? 50 : Math.max(1, Math.min(500, filter.getSize()));
        if (filter.getFromDate() != null && filter.getToDate() != null
                && filter.getFromDate().isAfter(filter.getToDate())) {
            throw new IllegalArgumentException("Ngày bắt đầu không được lớn hơn ngày kết thúc.");
        }
        List<String> states = normalizeStates(filter.getStates());
        // Nguon PO chi doc qua SDK; receipt va log chi doc trong schema INV.
        List<Map<String, Object>> sourceHeaders;
        try {
            sourceHeaders = referenceSupport.sourceHeaders(context.getCompanyId(), requestedCodes);
        } catch (RuntimeException exception) {
            String path = filter.getCodes() == null || filter.getCodes().isEmpty()
                    ? "/gr-header/inventory-refs" : "/gr-header/get-by-codes";
            throw SyncAuditMessages.readFailure("SCM PO qua API " + path, exception);
        }
        List<Map<String, Object>> sources = sourceHeaders.stream().filter(row -> matches(row, filter)).toList();
        Map<String, Map<String, Object>> receipts = new HashMap<>();
        Map<String, Map<String, Object>> logs = new HashMap<>();
        List<String> codes = sources.stream().map(row -> (String) row.get("code")).distinct().toList();
        // Đọc đủ receipt/log trước vòng ghép; bind mảng để số query/tham số không tăng theo số mã GR.
        if (!codes.isEmpty()) {
            Map<String, Object> params = Map.of("cid", context.getCompanyId(),
                    "codes", codes,
                    "app", Application.scm_po_service.getValue(), "type", TransactionType.GR_PO.getValue(),
                    "inactive", STATUS_INACTIVE);
            // data lưu dạng text ở schema cũ; chuẩn hóa trước khi dùng toán tử JSON, không đổi DDL/dữ liệu.
            query("scm_inv_service.inv_header", """
                    SELECT DISTINCT ON (code) code, id AS inv_header_id, status AS inv_status,
                        create_date AS inv_create_date FROM scm_inv_service.inv_header
                    WHERE company_id=:cid AND application=:app AND trans_type=:type AND status<>:inactive
                      AND code=ANY(:codes)
                      AND COALESCE(NULLIF(BTRIM(data::text),'')::jsonb->>'grPoManual','false')<>'true'
                      AND (NULLIF(BTRIM(data::text),'')::jsonb->>'grPoSourceCode' IS NULL
                        OR NULLIF(BTRIM(data::text),'')::jsonb->>'grPoSourceCode'=code)
                    ORDER BY code, create_date DESC NULLS LAST, id DESC
                    """, params).forEach(row -> receipts.put((String) row.get("code"), row));
            Map<String, Object> logParams = new HashMap<>(params);
            logParams.put("receiptCodes", new SqlArrayValue("text", receipts.keySet().toArray()));
            // Duyệt Kho ghi type=GR, còn nhận đồng bộ ghi GR-PO. Chỉ nhận GR của receipt PO đã xác minh.
            // Một lần duyệt thành công mới phải thay lỗi sync cũ; không dùng ngày kết thúc để đảo thứ tự lượt.
            query("scm_inv_service.log_sync_data", """
                    SELECT DISTINCT ON (code) code, id AS log_id, type AS log_type,
                        state AS log_state, method AS log_method,
                        create_date AS log_create_date, start_date AS log_start_date, end_date AS log_end_date,
                        CASE WHEN UPPER(state) IN ('ERROR','FAILED') THEN message_error END AS message_error
                    FROM scm_inv_service.log_sync_data
                    WHERE company_id=:cid AND code=ANY(:codes)
                      AND (type IN ('GR-PO','GR_PO') OR (type='GR' AND code=ANY(:receiptCodes)))
                    ORDER BY code, create_date DESC NULLS LAST, id DESC
                    """, logParams).forEach(row -> logs.put((String) row.get("code"), row));
        }
        // Summary tinh truoc loc states; content loc truoc phan trang.
        Map<String, Long> summary = new LinkedHashMap<>();
        List.of(NOT_IN_INV, SYNC_ERROR, SYNC_PENDING, SYNCED).forEach(state -> summary.put(state, 0L));
        List<Map<String, Object>> content = new ArrayList<>();
        for (Map<String, Object> source : sources) {
            String code = (String) source.get("code");
            Map<String, Object> receipt = receipts.getOrDefault(code, Map.of());
            Map<String, Object> log = logs.getOrDefault(code, Map.of());
            boolean failed = Set.of("ERROR", "FAILED")
                    .contains(String.valueOf(log.get("log_state")).toUpperCase(Locale.ROOT));
            // SYNCED chi co nghia da co receipt; inv_status va marker PO van duoc tra rieng.
            boolean pending = !log.isEmpty() && !failed
                    && !Set.of("SUCCESS", "APPROVED")
                    .contains(String.valueOf(log.get("log_state")).toUpperCase(Locale.ROOT));
            String state = failed ? SYNC_ERROR : pending ? SYNC_PENDING : receipt.isEmpty() ? NOT_IN_INV : SYNCED;
            summary.merge(state, 1L, Long::sum);
            if (states.isEmpty() ? SYNCED.equals(state) : !states.contains(state)) {
                continue;
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("po_id", source.get("id"));
            for (String key : List.of("code", "trans_code", "document_date", "trans_date")) {
                row.put(key, source.get(key));
            }
            row.put("po_total_amount", source.get("total_amount"));
            row.put("po_sync_marker", source.get("inventory_synced"));
            row.put("sync_auto", source.get("sync_auto"));
            row.putAll(receipt);
            row.putAll(log);
            row.put("message_error", SyncAuditMessages.safeError((String) log.get("message_error")));
            row.put("sync_state", state);
            row.put("inventory_approved", Integer.valueOf(STATUS_APPROVED).equals(receipt.get("inv_status")));
            List<String> issues = new ArrayList<>();
            boolean approved = Integer.valueOf(STATUS_APPROVED).equals(receipt.get("inv_status"));
            if (Boolean.TRUE.equals(source.get("inventory_synced")) && !approved) {
                issues.add(receipt.isEmpty() ? "PO_MARKED_WITHOUT_INV" : "PO_MARKED_BUT_INV_NOT_APPROVED");
            }
            if (Boolean.FALSE.equals(source.get("inventory_synced")) && approved) {
                issues.add("INV_APPROVED_PO_MARKER_FALSE");
            }
            if (receipt.isEmpty() && Set.of("SUCCESS", "APPROVED")
                    .contains(String.valueOf(log.get("log_state")).toUpperCase(Locale.ROOT))) {
                issues.add("LOG_SUCCESS_BUT_INV_MISSING");
            }
            row.put("issues", issues);
            row.put("can_sync_again", receipt.isEmpty() && !pending);
            row.put("suggested_action", pending ? "WAIT_OR_INSPECT"
                    : receipt.isEmpty() ? "RETRY_SYNC" : failed ? "INSPECT_AND_RESYNC" : null);
            content.add(row);
        }
        // Phan trang sau khi loc trang thai de totalElements va summary khong lech nhau.
        content.sort(Comparator.<Map<String, Object>, Date>comparing(row -> (Date) row.get("document_date"),
                Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(row -> ((Number) row.get("po_id")).longValue(), Comparator.reverseOrder()));
        long total = content.size();
        int from = (int) Math.min(total, (long) page * size);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", content.subList(from, (int) Math.min(total, (long) from + size)));
        result.put("summary", summary);
        result.put("page", page);
        result.put("size", size);
        result.put("totalElements", total);
        result.put("totalPages", (total + size - 1) / size);
        Set<String> eligibleCodes = sourceHeaders.stream().map(row -> (String) row.get("code"))
                .collect(Collectors.toSet());
        result.put("sourceNotFoundCodes", requestedCodes.stream()
                .filter(code -> !eligibleCodes.contains(code)).toList());
        return result;
    }

    private List<Map<String, Object>> query(String table, String sql, Map<String, Object> params) {
        List<?> codes = (List<?>) params.get("codes");
        Map<String, Object> bindings = new HashMap<>(params);
        // Spring tạo JDBC Array trên connection của query và giải phóng sau khi đọc, kể cả khi lỗi.
        bindings.put("codes", new SqlArrayValue("text", codes.toArray()));
        try {
            return jdbcTemplate.queryForList(sql, bindings);
        } catch (DataAccessException exception) {
            String preview = codes.subList(0, Math.min(10, codes.size())).toString();
            if (codes.size() > 10) {
                preview += " (hiển thị 10/" + codes.size() + " mã)";
            }
            throw SyncAuditMessages.readFailure("SCM INV, bảng " + table + ", công ty " + params.get("cid")
                    + ", nhóm mã GR " + preview, exception);
        }
    }

    private boolean matches(Map<String, Object> source, GrPoSyncAuditRequest filter) {
        String keyword = filter.getKeyword() == null ? "" : filter.getKeyword().trim().toLowerCase(Locale.ROOT);
        if (!keyword.isEmpty() && !String.valueOf(source.get("code")).toLowerCase(Locale.ROOT).contains(keyword)
                && !String.valueOf(source.get("trans_code")).toLowerCase(Locale.ROOT).contains(keyword)) {
            return false;
        }
        Date date = (Date) (source.get("document_date") == null
                ? source.get("trans_date") : source.get("document_date"));
        LocalDate day = date == null ? null : date.toInstant().atZone(DateUtils.DEFAULT_ZONE_ID).toLocalDate();
        return (filter.getFromDate() == null || day != null && !day.isBefore(filter.getFromDate()))
                && (filter.getToDate() == null || day != null && !day.isAfter(filter.getToDate()));
    }

    private List<String> normalizeStates(List<String> requested) {
        if (requested == null || requested.isEmpty()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String value : requested) {
            if (value == null || value.isBlank()) {
                continue;
            }
            String state = value.trim().toUpperCase(Locale.ROOT);
            if (!VALID_STATES.contains(state)) {
                throw new IllegalArgumentException("Trạng thái đồng bộ không hợp lệ: " + value);
            }
            if (!result.contains(state)) {
                result.add(state);
            }
        }
        return result;
    }
}
