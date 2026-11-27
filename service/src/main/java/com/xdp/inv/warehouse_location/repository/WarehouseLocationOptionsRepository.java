package com.xdp.inv.warehouse_location.repository;

import com.xdp.inv.warehouse_location.dto.*;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.*;
import org.springframework.jdbc.core.namedparam.*;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import java.util.Locale;
import java.util.List;
import java.util.Objects;

@Repository
@RequiredArgsConstructor
@Slf4j
@Deprecated(forRemoval = true)
public class WarehouseLocationOptionsRepository {
    private static final String OPTIONS_SQL = """
            -- API chọn nhiều cấp: warehouseIds=[W1,W2] lấy ZONE của cả hai kho.
            -- zoneIds=[Z1,Z2] lấy RACK thuộc hai khu; rackIds=[K1,K2] lấy ROW thuộc hai kệ.
            -- Duyệt tổ tiên thay vì giả định cha trực tiếp; chỉ nối trong cùng company và kho.
            -- UNION loại cặp lặp để chu trình không làm query vô hạn. Không tạo/sửa danh mục.
            WITH RECURSIVE ancestors(location_id, ancestor_id, warehouse_id) AS (
                SELECT id, id, warehouse_id FROM {schema}.warehouse_location WHERE company_id = :companyId
                UNION
                SELECT a.location_id, p.id, a.warehouse_id FROM ancestors a
                JOIN {schema}.warehouse_location n ON n.id = a.ancestor_id
                    AND n.company_id = :companyId AND n.warehouse_id = a.warehouse_id
                JOIN {schema}.warehouse_location p ON p.id = n.parent_id
                    AND p.company_id = :companyId AND p.warehouse_id = a.warehouse_id
            ), filtered AS (
                SELECT l.id, l.code, l.name, CAST(:level AS varchar) AS type, l.warehouse_id,
                    w.code warehouse_code, w.name warehouse_name, l.parent_id, p.code parent_code, l.status
                FROM {schema}.warehouse_location l
                JOIN {schema}.warehouse w ON w.id = l.warehouse_id AND w.company_id = :companyId
                LEFT JOIN {schema}.warehouse_location p ON p.id = l.parent_id
                    AND p.company_id = :companyId AND p.warehouse_id = l.warehouse_id
                WHERE l.company_id = :companyId
                    AND (UPPER(TRIM(l.type)) = :level OR (:level = 'ROW' AND UPPER(TRIM(l.type)) IN ('CELL', 'BIN')))
                    AND (-1 IN (:siteIds) OR w.site_id IN (:siteIds))
                    AND ('#' IN (:siteCodes) OR EXISTS (SELECT 1 FROM {schema}.site s
                        WHERE s.id = w.site_id AND s.company_id = :companyId AND UPPER(s.code) IN (:siteCodes)))
                    AND (-1 IN (:warehouseIds) OR w.id IN (:warehouseIds))
                    AND ('#' IN (:warehouseCodes) OR UPPER(w.code) IN (:warehouseCodes))
                    AND ((-1 IN (:zoneIds) AND '#' IN (:zoneCodes)) OR EXISTS (
                        SELECT 1 FROM ancestors a JOIN {schema}.warehouse_location z ON z.id = a.ancestor_id
                            AND z.company_id = :companyId AND z.warehouse_id = a.warehouse_id
                        WHERE a.location_id = l.id AND UPPER(TRIM(z.type)) = 'ZONE'
                            AND (-1 IN (:zoneIds) OR z.id IN (:zoneIds))
                            AND ('#' IN (:zoneCodes) OR UPPER(z.code) IN (:zoneCodes))))
                    AND ((-1 IN (:rackIds) AND '#' IN (:rackCodes)) OR EXISTS (
                        SELECT 1 FROM ancestors a JOIN {schema}.warehouse_location r ON r.id = a.ancestor_id
                            AND r.company_id = :companyId AND r.warehouse_id = a.warehouse_id
                        WHERE a.location_id = l.id AND UPPER(TRIM(r.type)) = 'RACK'
                            AND (-1 IN (:rackIds) OR r.id IN (:rackIds))
                            AND ('#' IN (:rackCodes) OR UPPER(r.code) IN (:rackCodes))))
                    AND (CAST(:status AS integer) IS NULL OR l.status = CAST(:status AS integer))
                    AND LOWER(CONCAT_WS(' ', l.code, l.name)) LIKE :keyword
            ), totals AS (SELECT COUNT(*) total_elements FROM filtered),
            paged AS (SELECT * FROM filtered ORDER BY warehouse_code, code, id LIMIT :limit OFFSET :offset)
            -- Trang vượt dữ liệu vẫn có total_elements; không sinh option ID=0 cho trang rỗng.
            SELECT p.*, t.total_elements FROM totals t LEFT JOIN paged p ON TRUE
            ORDER BY p.warehouse_code, p.code, p.id
            """;
    private final NamedParameterJdbcTemplate jdbc;
    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema;

    // Danh mục có phân trang; bộ lọc nhiều cấp áp dụng trước count và LIMIT.
    @Transactional(readOnly = true)
    public Page<WarehouseLocationOption> locationOptions(
            Long companyId, WarehouseLocationLevel level,
            WarehouseLocationOptionsRequest request, int page, int size
    ) {
        var params = new MapSqlParameterSource()
                .addValue("companyId", companyId)
                .addValue("level", level == WarehouseLocationLevel.CELL ? "ROW" : level.name())
                .addValue("status", request.getStatus())
                .addValue("keyword", keywordPattern(request.getKeyword()))
                .addValue("limit", size)
                .addValue("offset", (long) page * size);
        params.addValue("siteIds", ids(request.getSiteIds()));
        params.addValue("siteCodes", codes(request.getSiteCodes()));
        params.addValue("warehouseIds", ids(request.getWarehouseIds()));
        params.addValue("warehouseCodes", codes(request.getWarehouseCodes()));
        params.addValue("zoneIds", ids(request.getZoneIds()));
        params.addValue("zoneCodes", codes(request.getZoneCodes()));
        params.addValue("rackIds", ids(request.getRackIds()));
        params.addValue("rackCodes", codes(request.getRackCodes()));
        try {
            var rows = jdbc.queryForList(OPTIONS_SQL.replace("{schema}", schema), params);
            if (rows.isEmpty()) {
                throw new BusinessException(ValidationCode.warehouse_location_options_query_failed);
            }
            long count = ((Number) rows.getFirst().get("total_elements")).longValue();
            var content = rows.stream().filter(row -> row.get("id") != null)
                    .map(row -> new WarehouseLocationOption(
                            ((Number) row.get("id")).longValue(), (String) row.get("code"),
                            (String) row.get("name"), (String) row.get("type"),
                            ((Number) row.get("warehouse_id")).longValue(),
                            (String) row.get("warehouse_code"), (String) row.get("warehouse_name"),
                            row.get("parent_id") == null ? null : ((Number) row.get("parent_id")).longValue(),
                            (String) row.get("parent_code"),
                            row.get("status") == null ? null : ((Number) row.get("status")).intValue()))
                    .toList();
            return new PageImpl<>(content,
                    PageRequest.of(page, size), count);
        } catch (DataAccessException exception) {
            log.error("Cannot query warehouse location options for company {}", companyId, exception);
            throw failure(ValidationCode.warehouse_location_options_query_failed, exception);
        }
    }


    // Sentinel chỉ dùng cho danh sách rỗng, không tạo query IN () không hợp lệ.
    private List<Long> ids(List<Long> values) {
        var normalized = values == null ? List.<Long>of()
                : values.stream().filter(Objects::nonNull).distinct().toList();
        return normalized.isEmpty() ? List.of(-1L) : normalized;
    }

    private List<String> codes(List<String> values) {
        var normalized = values == null ? List.<String>of()
                : values.stream().filter(Objects::nonNull).map(String::trim)
                .filter(value -> !value.isEmpty()).map(value -> value.toUpperCase(Locale.ROOT))
                .distinct().toList();
        return normalized.isEmpty() ? List.of("#") : normalized;
    }

    private String keywordPattern(String keyword) {
        return keyword == null || keyword.isBlank() ? "%%" : "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
    }

    private static BusinessException failure(ValidationCode code, Exception cause) {
        var exception = new BusinessException(code);
        exception.initCause(cause);
        return exception;
    }
}

