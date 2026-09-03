package com.xdp.inv.migrate.service.grpo;

import com.xdp.inv.migrate.constant.MigrationConstants;

import com.xdp.inv.migrate.dto.grpo.GrPoSyncAuditRequest;

import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Tra soat truc tiep GR da duyet o PO voi du lieu va log xu ly o INV. */
@Service
@RequiredArgsConstructor
public class GrPoSyncAuditService {

    static final String NOT_IN_INV = "NOT_IN_INV";
    static final String SYNC_ERROR = "SYNC_ERROR";
    static final String SYNCED = "SYNCED";
    private static final String SOURCE_APPLICATION = MigrationConstants.Application.PO_SERVICE;
    private static final Set<String> VALID_STATES = Set.of(NOT_IN_INV, SYNC_ERROR, SYNCED);

    private final NamedParameterJdbcTemplate jdbcTemplate;

    @Value("${migrate.po-schema:scm_po_service}")
    private String poSchema;

    public Map<String, Object> search(RequestContext context, GrPoSyncAuditRequest request) {
        GrPoSyncAuditRequest filter = request == null
                ? new GrPoSyncAuditRequest() : request;
        int page = filter.getPage() == null ? 0 : Math.max(0, filter.getPage());
        int size = filter.getSize() == null ? 50 : Math.max(1, Math.min(500, filter.getSize()));
        if (filter.getFromDate() != null && filter.getToDate() != null
                && filter.getFromDate().isAfter(filter.getToDate())) {
            throw new IllegalArgumentException("fromDate must not be after toDate");
        }
        List<String> states = normalizeStates(filter.getStates());

        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("companyId", context.getCompanyId())
                .addValue("sourceApplication", SOURCE_APPLICATION)
                .addValue("limit", size)
                .addValue("offset", (long) page * size);

        String baseSql = buildBaseSql(filter, states, params);
        Long total = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM (" + baseSql + ") audit_count", params, Long.class);

        String dataSql = "SELECT * FROM (" + baseSql + ") audit_data "
                + "ORDER BY document_date DESC NULLS LAST, po_id DESC LIMIT :limit OFFSET :offset";
        List<Map<String, Object>> content = jdbcTemplate.queryForList(dataSql, params);

        long totalElements = total == null ? 0 : total;
        Map<String, Long> summary = loadSummary(context.getCompanyId(), filter);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("content", content);
        result.put("summary", summary);
        result.put("page", page);
        result.put("size", size);
        result.put("totalElements", totalElements);
        result.put("totalPages", totalElements == 0 ? 0 : (totalElements + size - 1) / size);
        return result;
    }

    private String buildBaseSql(GrPoSyncAuditRequest filter, List<String> states,
                                MapSqlParameterSource params) {
        StringBuilder where = new StringBuilder(" WHERE gh.company_id = :companyId AND gh.status = 1");
        addSourceFilters(where, filter, params);

        String classified = "CASE "
                + "WHEN UPPER(COALESCE(ls.state, '')) IN ('ERROR', 'FAILED') THEN 'SYNC_ERROR' "
                + "WHEN ih.id IS NULL THEN 'NOT_IN_INV' ELSE 'SYNCED' END";
        if (states.isEmpty()) {
            where.append(" AND (").append(classified).append(") <> 'SYNCED'");
        } else {
            where.append(" AND (").append(classified).append(") IN (:auditStates)");
            params.addValue("auditStates", states);
        }

        return "SELECT gh.id AS po_id, gh.code, gh.trans_code, gh.document_date, gh.trans_date, "
                + "gh.total_amount AS po_total_amount, gh.is_synced AS po_sync_marker, "
                + "ih.id AS inv_header_id, ih.status AS inv_status, ih.create_date AS inv_create_date, "
                + "ls.id AS log_id, ls.state AS log_state, ls.method AS log_method, "
                + "ls.start_date AS log_start_date, ls.end_date AS log_end_date, "
                + "ls.message_error, ls.stack_trace, " + classified + " AS sync_state, "
                + "CASE WHEN ih.id IS NULL THEN true ELSE false END AS can_sync_again, "
                + "CASE WHEN ih.id IS NULL THEN 'RETRY_SYNC' "
                + "WHEN UPPER(COALESCE(ls.state, '')) IN ('ERROR', 'FAILED') THEN 'INSPECT_AND_RESYNC' "
                + "ELSE NULL END AS suggested_action "
                + "FROM " + poSchema + ".gr_header gh "
                + "LEFT JOIN LATERAL (SELECT h.id, h.status, h.create_date "
                + "FROM scm_inv_service.inv_header h WHERE h.company_id = gh.company_id "
                + "AND h.code = gh.code AND h.application = :sourceApplication "
                + "ORDER BY h.create_date DESC NULLS LAST, h.id DESC LIMIT 1) ih ON true "
                + "LEFT JOIN LATERAL (SELECT l.id, l.state, l.method, l.start_date, l.end_date, "
                + "l.message_error, l.stack_trace FROM scm_inv_service.log_sync_data l "
                + "WHERE l.company_id = gh.company_id AND l.code = gh.code "
                + "AND (l.type = 'GR-PO' OR l.type = 'GR_PO') "
                + "ORDER BY COALESCE(l.end_date, l.start_date, l.create_date) DESC, l.id DESC LIMIT 1) ls ON true"
                + where;
    }

    private Map<String, Long> loadSummary(Long companyId, GrPoSyncAuditRequest filter) {
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("companyId", companyId)
                .addValue("sourceApplication", SOURCE_APPLICATION);
        StringBuilder where = new StringBuilder(" WHERE gh.company_id = :companyId AND gh.status = 1");
        addSourceFilters(where, filter, params);
        String state = "CASE WHEN UPPER(COALESCE(ls.state, '')) IN ('ERROR', 'FAILED') THEN 'SYNC_ERROR' "
                + "WHEN ih.id IS NULL THEN 'NOT_IN_INV' ELSE 'SYNCED' END";
        String sql = "SELECT " + state + " AS sync_state, COUNT(*) AS total FROM " + poSchema + ".gr_header gh "
                + "LEFT JOIN LATERAL (SELECT h.id FROM scm_inv_service.inv_header h "
                + "WHERE h.company_id = gh.company_id AND h.code = gh.code "
                + "AND h.application = :sourceApplication ORDER BY h.create_date DESC NULLS LAST, h.id DESC LIMIT 1) ih ON true "
                + "LEFT JOIN LATERAL "
                + "(SELECT l.state FROM scm_inv_service.log_sync_data l WHERE l.company_id = gh.company_id "
                + "AND l.code = gh.code AND (l.type = 'GR-PO' OR l.type = 'GR_PO') "
                + "ORDER BY COALESCE(l.end_date, l.start_date, l.create_date) DESC, l.id DESC LIMIT 1) ls ON true"
                + where + " GROUP BY 1";
        Map<String, Long> summary = new LinkedHashMap<>();
        summary.put(NOT_IN_INV, 0L);
        summary.put(SYNC_ERROR, 0L);
        summary.put(SYNCED, 0L);
        for (Map<String, Object> row : jdbcTemplate.queryForList(sql, params)) {
            summary.put(String.valueOf(row.get("sync_state")), ((Number) row.get("total")).longValue());
        }
        return summary;
    }

    private void addSourceFilters(StringBuilder where, GrPoSyncAuditRequest filter,
                                  MapSqlParameterSource params) {
        if (filter.getCodes() != null && !filter.getCodes().isEmpty()) {
            List<String> codes = filter.getCodes().stream().filter(s -> s != null && !s.isBlank()).toList();
            if (!codes.isEmpty()) {
                where.append(" AND gh.code IN (:codes)");
                params.addValue("codes", codes);
            }
        }
        if (filter.getKeyword() != null && !filter.getKeyword().isBlank()) {
            where.append(" AND (LOWER(gh.code) LIKE :keyword OR LOWER(COALESCE(gh.trans_code, '')) LIKE :keyword)");
            params.addValue("keyword", "%" + filter.getKeyword().trim().toLowerCase(Locale.ROOT) + "%");
        }
        LocalDate fromDate = filter.getFromDate();
        LocalDate toDate = filter.getToDate();
        if (fromDate != null) {
            where.append(" AND COALESCE(gh.document_date, gh.trans_date) >= :fromDate");
            params.addValue("fromDate", fromDate);
        }
        if (toDate != null) {
            where.append(" AND COALESCE(gh.document_date, gh.trans_date) < :toDateExclusive");
            params.addValue("toDateExclusive", toDate.plusDays(1));
        }
    }

    private List<String> normalizeStates(List<String> requested) {
        if (requested == null || requested.isEmpty()) return List.of();
        List<String> result = new ArrayList<>();
        for (String value : requested) {
            if (value == null || value.isBlank()) continue;
            String state = value.trim().toUpperCase(Locale.ROOT);
            if (!VALID_STATES.contains(state)) {
                throw new IllegalArgumentException("Unsupported sync state: " + value);
            }
            if (!result.contains(state)) result.add(state);
        }
        return result;
    }
}
