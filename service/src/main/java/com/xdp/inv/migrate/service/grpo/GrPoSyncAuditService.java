package com.xdp.inv.migrate.service.grpo;

import com.xdp.inv.migrate.dto.grpo.GrPoSyncAuditRequest;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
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

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.*;

/** Tra soat PO qua API, chi doc phieu va log thuoc schema INV. */
@Service
@RequiredArgsConstructor
public class GrPoSyncAuditService {
    static final String NOT_IN_INV = "NOT_IN_INV";
    static final String SYNC_ERROR = "SYNC_ERROR";
    static final String SYNCED = "SYNCED";
    private static final Set<String> VALID_STATES = Set.of(NOT_IN_INV, SYNC_ERROR, SYNCED);

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final GrPoMigrationReferenceSupport referenceSupport;

    public Map<String, Object> search(RequestContext context, GrPoSyncAuditRequest request) {
        GrPoSyncAuditRequest filter = request == null ? new GrPoSyncAuditRequest() : request;
        int page = filter.getPage() == null ? 0 : Math.max(0, filter.getPage());
        int size = filter.getSize() == null ? 50 : Math.max(1, Math.min(500, filter.getSize()));
        if (filter.getFromDate() != null && filter.getToDate() != null
                && filter.getFromDate().isAfter(filter.getToDate())) {
            throw new IllegalArgumentException("Ngày bắt đầu không được lớn hơn ngày kết thúc.");
        }
        List<String> states = normalizeStates(filter.getStates());
        // Nguon PO chi doc qua SDK; receipt va log chi doc trong schema INV.
        List<Map<String, Object>> sources = referenceSupport.sourceHeaders(context.getCompanyId(), filter.getCodes())
                .stream().filter(row -> matches(row, filter)).toList();
        Map<String, Map<String, Object>> receipts = new HashMap<>();
        Map<String, Map<String, Object>> logs = new HashMap<>();
        List<String> codes = sources.stream().map(row -> (String) row.get("code")).toList();
        // Ghep theo batch de khong query receipt/log cho tung GR.
        for (int start = 0; start < codes.size(); start += 200) {
            Map<String, Object> params = Map.of("cid", context.getCompanyId(),
                    "codes", codes.subList(start, Math.min(start + 200, codes.size())),
                    "app", Application.scm_po_service.getValue(), "type", TransactionType.GR_PO.getValue(),
                    "inactive", STATUS_INACTIVE);
            jdbcTemplate.queryForList("""
                    SELECT DISTINCT ON (code) code, id AS inv_header_id, status AS inv_status,
                        create_date AS inv_create_date FROM scm_inv_service.inv_header
                    WHERE company_id=:cid AND application=:app AND trans_type=:type AND status<>:inactive
                      AND code IN (:codes) AND COALESCE(data->>'grPoManual','false')<>'true'
                      AND (data->>'grPoSourceCode' IS NULL OR data->>'grPoSourceCode'=code)
                    ORDER BY code, create_date DESC NULLS LAST, id DESC
                    """, params).forEach(row -> receipts.put((String) row.get("code"), row));
            jdbcTemplate.queryForList("""
                    SELECT DISTINCT ON (code) code, id AS log_id, state AS log_state, method AS log_method,
                        start_date AS log_start_date, end_date AS log_end_date, message_error, stack_trace
                    FROM scm_inv_service.log_sync_data
                    WHERE company_id=:cid AND code IN (:codes) AND type IN ('GR-PO','GR_PO')
                    ORDER BY code, COALESCE(end_date,start_date,create_date) DESC, id DESC
                    """, params).forEach(row -> logs.put((String) row.get("code"), row));
        }
        // Summary tinh truoc loc states; content loc truoc phan trang.
        Map<String, Long> summary = new LinkedHashMap<>();
        VALID_STATES.forEach(state -> summary.put(state, 0L));
        List<Map<String, Object>> content = new ArrayList<>();
        for (Map<String, Object> source : sources) {
            String code = (String) source.get("code");
            Map<String, Object> receipt = receipts.getOrDefault(code, Map.of());
            Map<String, Object> log = logs.getOrDefault(code, Map.of());
            boolean failed = Set.of("ERROR", "FAILED")
                    .contains(String.valueOf(log.get("log_state")).toUpperCase(Locale.ROOT));
            // SYNCED chi co nghia da co receipt; inv_status va marker PO van duoc tra rieng.
            String state = failed ? SYNC_ERROR : receipt.isEmpty() ? NOT_IN_INV : SYNCED;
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
            row.put("sync_state", state);
            row.put("can_sync_again", receipt.isEmpty());
            row.put("suggested_action", receipt.isEmpty() ? "RETRY_SYNC" : failed ? "INSPECT_AND_RESYNC" : null);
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
        return result;
    }

    private boolean matches(Map<String, Object> source, GrPoSyncAuditRequest filter) {
        String keyword = filter.getKeyword() == null ? "" : filter.getKeyword().trim().toLowerCase(Locale.ROOT);
        if (!keyword.isEmpty() && !String.valueOf(source.get("code")).toLowerCase(Locale.ROOT).contains(keyword)
                && !String.valueOf(source.get("trans_code")).toLowerCase(Locale.ROOT).contains(keyword)) {
            return false;
        }
        Date date = (Date) (source.get("document_date") == null ? source.get("trans_date") : source.get("document_date"));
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
