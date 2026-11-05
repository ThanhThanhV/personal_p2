package com.xdp.inv.migrate.service.syncaudit;

import com.xdp.inv.migrate.dto.syncaudit.SyncAuditSearchRequest;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.DateUtils;
import org.springframework.jdbc.support.SqlArrayValue;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class SyncAuditFilters {

    private static final Set<String> STATES = Set.of("SUCCESS", "APPROVED", "ERROR", "FAILED", "INIT", "UNKNOWN");

    private SyncAuditFilters() {
    }

    static Map<String, Object> bindings(Long companyId, SyncAuditSearchRequest request, boolean history) {
        requireCompany(companyId);
        int page = request.getPage() == null ? 0 : request.getPage();
        int size = request.getSize() == null ? 50 : request.getSize();
        if (page < 0 || size < 1 || size > 500) {
            throw new BusinessException("sync_audit.validate.page");
        }
        LocalDate from = request.getFromDate();
        LocalDate to = request.getToDate();
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException("sync_audit.validate.dates");
        }
        List<String> codes = codes(request.getCodes(), history);
        List<String> types = normalized(request.getTypes(), 50, 64, true);
        types.replaceAll(value -> "GR_PO".equals(value) ? "GR-PO" : value);
        List<String> states = normalized(request.getStates(), 6, 32, true);
        if (!STATES.containsAll(states)) {
            throw new BusinessException("sync_audit.validate.states");
        }
        String keyword = request.getKeyword() == null ? "" : request.getKeyword().trim();
        if (keyword.length() > 200) {
            throw new BusinessException("sync_audit.validate.filters");
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("cid", companyId);
        params.put("allCodes", codes.isEmpty());
        params.put("codes", new SqlArrayValue("text", codes.toArray()));
        params.put("allTypes", types.isEmpty());
        params.put("types", new SqlArrayValue("text", types.toArray()));
        params.put("allStates", states.isEmpty());
        params.put("states", new SqlArrayValue("text", states.toArray()));
        params.put("keyword", keyword.toLowerCase(Locale.ROOT));
        params.put("fromDate", from == null ? null : from.atStartOfDay(DateUtils.DEFAULT_ZONE_ID).toOffsetDateTime());
        params.put("toDate", to == null ? null
                : to.plusDays(1).atStartOfDay(DateUtils.DEFAULT_ZONE_ID).toOffsetDateTime());
        params.put("limit", size);
        params.put("offset", (long) page * size);
        return params;
    }

    static void requireCompany(Long companyId) {
        if (companyId == null || companyId <= 0) {
            throw new BusinessException("sync_audit.validate.company");
        }
    }

    static List<String> codes(List<String> requested, boolean required) {
        List<String> codes = normalized(requested, 500, 128, false);
        // Body có codes nhưng chỉ chứa khoảng trắng phải báo lỗi, tránh vô tình quét toàn bộ tenant.
        if ((required || requested != null && !requested.isEmpty()) && codes.isEmpty()) {
            throw new BusinessException("sync_audit.validate.codes");
        }
        return codes;
    }

    private static List<String> normalized(List<String> values, int maxCount, int maxLength, boolean upper) {
        if (values == null || values.isEmpty()) {
            return new ArrayList<>();
        }
        if (values.size() > maxCount) {
            throw new BusinessException("sync_audit.validate.filters");
        }
        List<String> result = new ArrayList<>();
        for (String value : values) {
            if (value == null || value.isBlank() || value.length() > maxLength) {
                throw new BusinessException("sync_audit.validate.filters");
            }
            String normalized = upper ? value.trim().toUpperCase(Locale.ROOT) : value.trim();
            if (!result.contains(normalized)) {
                result.add(normalized);
            }
        }
        return result;
    }
}
