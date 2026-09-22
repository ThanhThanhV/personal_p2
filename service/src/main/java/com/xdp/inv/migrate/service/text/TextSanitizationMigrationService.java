package com.xdp.inv.migrate.service.text;

import com.xdp.inv.migrate.dto.text.InvalidCharacterDetail;
import com.xdp.inv.migrate.dto.text.TextSanitizationCleanResponse;
import com.xdp.inv.migrate.dto.text.TextSanitizationIssue;
import com.xdp.inv.migrate.dto.text.TextSanitizationRequest;
import com.xdp.inv.migrate.dto.text.TextSanitizationScanResponse;
import com.xdp.inv.migrate.dto.text.TextSanitizationTableColumns;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.client.CategoryClient;
import com.xdp.scm_inv.sdk.client.ItemClient;
import com.xdp.scm_inv.sdk.client.SiteClient;
import com.xdp.scm_inv.sdk.client.WarehouseClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.sql.Statement;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Cong cu migration co kiem soat de tim va loai bo ky tu dieu khien lam hong text.
 * Ten bang/cot chi duoc dung sau khi da doi chieu information_schema cua schema hien tai.
 */
@Service
@Slf4j
public class TextSanitizationMigrationService {

    static final int TRANSACTION_TIMEOUT_SECONDS = 30;
    static final int DEFAULT_SCAN_LIMIT = 100;
    static final int MAX_SCAN_LIMIT = 200;
    static final int MAX_CLEAN_IDS = 500;
    private static final int MAX_COLUMNS = 20;
    private static final int MAX_RESPONSE_VALUE_CODE_POINTS = 500;
    private static final int MAX_CHARACTER_DETAILS = 20;
    private static final Pattern IDENTIFIER = Pattern.compile("[a-z][a-z0-9_]*");
    private static final Set<String> TEXT_TYPES = Set.of("text", "character varying", "character");
    private static final Set<String> RESERVED_COLUMNS = Set.of("id", "company_id");
    private static final Set<String> AUDIT_COLUMNS = Set.of(
            "create_by", "create_date", "update_by", "modified_date", "version",
            "created_by", "created_date", "updated_by", "updated_date", "modified_by",
            "created_at", "updated_at", "last_modified_by", "last_modified_date");
    private static final int MAX_METADATA_TABLES = 100;

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ItemClient itemClient;
    private final SiteClient siteClient;
    private final WarehouseClient warehouseClient;
    private final CategoryClient categoryClient;
    private final String schema;

    public TextSanitizationMigrationService(
            NamedParameterJdbcTemplate jdbcTemplate,
            ItemClient itemClient,
            SiteClient siteClient,
            WarehouseClient warehouseClient,
            CategoryClient categoryClient,
            @Value("${DB_SCHEMA:scm_inv_service}") String schema
    ) {
        this.jdbcTemplate = jdbcTemplate;
        this.itemClient = itemClient;
        this.siteClient = siteClient;
        this.warehouseClient = warehouseClient;
        this.categoryClient = categoryClient;
        this.schema = normalizeIdentifier(schema, "schema");
    }

    /** Only advertise registered tables actually deployed with the required tenant scope. */
    @Transactional(readOnly = true, timeout = TRANSACTION_TIMEOUT_SECONDS)
    public List<String> tables(RequestContext context) {
        validateContext(context);
        List<String> registered = Arrays.stream(ApplicationConstants.EntityType.values())
                .map(ApplicationConstants.EntityType::getTableName).distinct().toList();
        String sql = """
                SELECT t.table_name
                FROM information_schema.tables t
                WHERE t.table_schema = :schema AND t.table_type = 'BASE TABLE'
                  AND t.table_name IN (:tableNames)
                  AND EXISTS (SELECT 1 FROM information_schema.columns c
                              WHERE c.table_schema = t.table_schema AND c.table_name = t.table_name
                                AND c.column_name = 'id')
                  AND EXISTS (SELECT 1 FROM information_schema.columns c
                              WHERE c.table_schema = t.table_schema AND c.table_name = t.table_name
                                AND c.column_name = 'company_id')
                ORDER BY t.table_name
                """;
        return jdbcTemplate.queryForList(sql, new MapSqlParameterSource()
                .addValue("schema", schema).addValue("tableNames", registered), String.class);
    }

    /** Metadata only: supports selected tables or manually supplied physical table names. */
    @Transactional(readOnly = true, timeout = TRANSACTION_TIMEOUT_SECONDS)
    public List<TextSanitizationTableColumns> columns(RequestContext context, List<String> tableNames) {
        validateContext(context);
        if (tableNames == null || tableNames.isEmpty() || tableNames.size() > MAX_METADATA_TABLES) {
            throw new BusinessException(ApplicationConstants.ValidationCode.request_invalid);
        }
        List<String> normalized = tableNames.stream()
                .map(name -> normalizeIdentifier(name, "tableName")).distinct().toList();
        Map<String, List<Map<String, Object>>> metadata = new LinkedHashMap<>();
        queryMetadata(normalized).forEach(row -> metadata
                .computeIfAbsent(Objects.toString(row.get("table_name")), ignored -> new ArrayList<>()).add(row));
        List<TextSanitizationTableColumns> result = new ArrayList<>();
        for (String tableName : normalized) {
            List<String> selectable = validateMetadata(tableName, metadata.getOrDefault(tableName, List.of()))
                    .values().stream()
                    .filter(this::isTextColumn)
                    .map(ColumnMetadata::name)
                    .filter(name -> !RESERVED_COLUMNS.contains(name) && !AUDIT_COLUMNS.contains(name))
                    .toList();
            result.add(new TextSanitizationTableColumns(tableName, selectable));
        }
        return List.copyOf(result);
    }

    /**
     * Quet mot trang du lieu theo tenant va cursor ID.
     *
     * <p>Ham chi doc toi da {@code limit + 1} dong. Dong du ra duoc dung de xac dinh
     * {@code hasMore}, khong dua vao response. Cach nay giup quet bang lon theo keyset
     * pagination ma khong COUNT, OFFSET hoac nap toan bo bang vao bo nho.</p>
     *
     * <p>Moi o loi duoc tra ve gia tri goc da escape, gia tri sau khi lam sach va thong
     * tin tung control code. Ham nay khong cap nhat database.</p>
     */
    @Transactional(readOnly = true, timeout = TRANSACTION_TIMEOUT_SECONDS)
    public TextSanitizationScanResponse scan(RequestContext context, TextSanitizationRequest request) {
        validateContext(context);
        ValidatedTarget target = validateTarget(request);
        int limit = normalizeLimit(request.getLimit());
        Set<Long> ids = normalizeOptionalIds(request.getIds());
        Long afterId = normalizeAfterId(request.getAfterId());
        List<Map<String, Object>> loaded = loadRows(
                context, target, ids, afterId, limit + 1);
        boolean hasMore = loaded.size() > limit;
        List<Map<String, Object>> page = hasMore ? loaded.subList(0, limit) : loaded;

        List<TextSanitizationIssue> issues = new ArrayList<>();
        Set<Long> matchedIds = new LinkedHashSet<>();
        for (Map<String, Object> row : page) {
            Long id = rowId(row);
            for (String column : target.columns()) {
                String value = stringValue(row.get(column));
                if (!hasInvalidCharacters(value)) {
                    continue;
                }
                matchedIds.add(id);
                issues.add(toIssue(id, column, value));
            }
        }

        Long nextAfterId = page.isEmpty() ? afterId : rowId(page.get(page.size() - 1));
        TextSanitizationScanResponse response = TextSanitizationScanResponse.builder()
                .tableName(target.tableName())
                .columns(target.columns())
                .scannedRows(page.size())
                .matchedRows(matchedIds.size())
                .matchedCells(issues.size())
                .batchSize(limit)
                .scanMode(ids.isEmpty() ? "KEYSET_PAGE" : "ID_FILTERED_KEYSET_PAGE")
                .nextAfterId(nextAfterId)
                .hasMore(hasMore)
                .completed(!hasMore)
                .continuation(hasMore
                        ? "Gọi lại API scan với afterId=nextAfterId; không tăng limit để tránh tải DB đột biến."
                        : "Đã quét hết phạm vi của request hiện tại.")
                .issues(List.copyOf(issues))
                .build();
        log.info("Text migration scan: companyId={}, table={}, columns={}, scannedRows={}, matchedRows={}, "
                        + "matchedCells={}, nextAfterId={}, hasMore={}",
                context.getCompanyId(), target.tableName(), target.columns(), response.getScannedRows(),
                response.getMatchedRows(), response.getMatchedCells(), response.getNextAfterId(), response.isHasMore());
        return response;
    }

    /**
     * Lam sach cac ID da duoc operator xac nhan tu ket qua scan.
     *
     * <p>Service doc lai gia tri hien tai trong transaction, tinh gia tri moi va update
     * theo batch. Cau WHERE so sanh company_id, id va gia tri goc cua tat ca cot duoc
     * chon. Neu writer khac sua mot cot da chon sau buoc doc, update tra ve 0 va ID duoc
     * dua vao conflictIds thay vi ghi de du lieu moi.</p>
     *
     * <p>Chi cac ID update thanh cong moi duoc xoa cache. Viec xoa cache cua item, site,
     * warehouse va category duoc dang ky chay sau khi transaction commit.</p>
     */
    @Transactional(timeout = TRANSACTION_TIMEOUT_SECONDS)
    public TextSanitizationCleanResponse clean(RequestContext context, TextSanitizationRequest request) {
        validateContext(context);
        ValidatedTarget target = validateTarget(request);
        Set<Long> requestedIds = normalizeRequiredIds(request.getIds());
        List<Map<String, Object>> rows = loadRows(context, target, requestedIds, null, requestedIds.size());

        List<UpdateCandidate> candidates = new ArrayList<>();
        Set<Long> updatedIds = new LinkedHashSet<>();
        Set<Long> conflictIds = new LinkedHashSet<>();
        int updatedCells = 0;
        for (Map<String, Object> row : rows) {
            Long id = rowId(row);
            MapSqlParameterSource parameters = new MapSqlParameterSource()
                    .addValue("companyId", context.getCompanyId())
                    .addValue("id", id);
            int changedCells = 0;
            for (String column : target.columns()) {
                String original = stringValue(row.get(column));
                String sanitized = sanitize(original);
                parameters.addValue("old_" + column, original);
                parameters.addValue("new_" + column, sanitized);
                if (!Objects.equals(original, sanitized)) {
                    changedCells++;
                }
            }
            if (changedCells > 0) {
                candidates.add(new UpdateCandidate(id, parameters, changedCells));
            }
        }

        if (!candidates.isEmpty()) {
            SqlParameterSource[] updates = candidates.stream()
                    .map(UpdateCandidate::parameters)
                    .toArray(SqlParameterSource[]::new);
            int[] counts = jdbcTemplate.batchUpdate(updateSql(target), updates);
            if (counts.length != candidates.size()) {
                throw new IllegalStateException("Số kết quả cập nhật không khớp batch text migration.");
            }
            for (int index = 0; index < counts.length; index++) {
                int count = counts[index];
                UpdateCandidate candidate = candidates.get(index);
                if (count == 0) {
                    // Writer khac da doi it nhat mot cot sau buoc doc. Khong ghi de;
                    // tra ID de operator scan lai gia tri moi o request ke tiep.
                    conflictIds.add(candidate.id());
                    continue;
                }
                if (count > 1) {
                    throw new IllegalStateException(
                            "ID không duy nhất trong tenant; transaction migration phải rollback: " + candidate.id());
                }
                if (count < 0 && count != Statement.SUCCESS_NO_INFO) {
                    throw new IllegalStateException("Không xác định được kết quả cập nhật text migration.");
                }
                updatedIds.add(candidate.id());
                updatedCells += candidate.changedCells();
            }
        }

        Set<Long> unchangedIds = new LinkedHashSet<>(requestedIds);
        unchangedIds.removeAll(updatedIds);
        unchangedIds.removeAll(conflictIds);
        String cacheInvalidation = scheduleCacheInvalidation(context, target.tableName(), updatedIds);
        TextSanitizationCleanResponse response = TextSanitizationCleanResponse.builder()
                .tableName(target.tableName())
                .columns(target.columns())
                .requestedRows(requestedIds.size())
                .updatedRows(updatedIds.size())
                .updatedCells(updatedCells)
                .conflictedRows(conflictIds.size())
                .updatedIds(immutableOrderedSet(updatedIds))
                .unchangedIds(immutableOrderedSet(unchangedIds))
                .conflictIds(immutableOrderedSet(conflictIds))
                .concurrencyHandling(conflictIds.isEmpty()
                        ? "Không phát hiện thay đổi đồng thời."
                        : "Các conflictIds không bị ghi đè; hãy scan lại rồi clean ở batch sau.")
                .cacheInvalidation(cacheInvalidation)
                .build();
        log.info("Text migration clean: companyId={}, table={}, columns={}, requestedRows={}, updatedRows={}, "
                        + "updatedCells={}, conflictedRows={}, cacheInvalidation={}",
                context.getCompanyId(), target.tableName(), target.columns(), response.getRequestedRows(),
                response.getUpdatedRows(), response.getUpdatedCells(), response.getConflictedRows(),
                response.getCacheInvalidation());
        return response;
    }

    /** Bao dam request luon co tenant hop le, tranh query ngoai pham vi company. */
    private void validateContext(RequestContext context) {
        if (context == null || context.getCompanyId() == null || context.getCompanyId() <= 0) {
            throw new IllegalArgumentException("cid phải là ID công ty dương để bảo vệ tenant scope.");
        }
    }

    /**
     * Kiem tra ten bang/cot truoc khi ghep identifier vao SQL dong.
     * Bang phai nam trong DB_SCHEMA, la BASE TABLE, co id/company_id va cac cot yeu cau
     * phai thuoc nhom text. Gia tri du lieu van luon duoc bind bang parameter.
     */
    private ValidatedTarget validateTarget(TextSanitizationRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Request body is required.");
        }
        String tableName = normalizeIdentifier(request.getTableName(), "tableName");
        List<String> requestedColumns = normalizeColumns(request.getColumns());

        Map<String, ColumnMetadata> metadataByName = loadMetadata(tableName);
        for (String column : requestedColumns) {
            ColumnMetadata columnMetadata = metadataByName.get(column);
            if (columnMetadata == null) {
                throw new IllegalArgumentException("Cột không tồn tại trong bảng " + tableName + ": " + column);
            }
            if (!isTextColumn(columnMetadata)) {
                throw new IllegalArgumentException("Chỉ hỗ trợ cột text/varchar/char: " + column);
            }
        }
        return new ValidatedTarget(tableName, List.copyOf(requestedColumns));
    }

    private Map<String, ColumnMetadata> loadMetadata(String tableName) {
        return validateMetadata(tableName, queryMetadata(List.of(tableName)));
    }

    private List<Map<String, Object>> queryMetadata(List<String> tableNames) {
        String metadataSql = """
                SELECT c.table_name, c.column_name, c.data_type, t.table_type
                FROM information_schema.columns c
                JOIN information_schema.tables t
                  ON t.table_schema = c.table_schema AND t.table_name = c.table_name
                WHERE c.table_schema = :schema AND c.table_name IN (:tableNames)
                ORDER BY c.table_name, c.ordinal_position
                """;
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("schema", schema)
                .addValue("tableNames", tableNames);
        return jdbcTemplate.queryForList(metadataSql, parameters);
    }

    private Map<String, ColumnMetadata> validateMetadata(String tableName, List<Map<String, Object>> rows) {
        List<ColumnMetadata> metadata = rows.stream()
                .map(row -> new ColumnMetadata(
                        Objects.toString(row.get("column_name"), null),
                        Objects.toString(row.get("data_type"), null),
                        Objects.toString(row.get("table_type"), null)))
                .toList();
        if (metadata.isEmpty() || metadata.stream().anyMatch(column -> !"BASE TABLE".equals(column.tableType()))) {
            throw new IllegalArgumentException("Bảng không tồn tại hoặc không phải bảng dữ liệu trong schema Inventory: " + tableName);
        }

        Map<String, ColumnMetadata> metadataByName = new LinkedHashMap<>();
        metadata.forEach(column -> metadataByName.put(column.name(), column));
        requireColumn(metadataByName, "id");
        requireColumn(metadataByName, "company_id");
        return metadataByName;
    }

    /**
     * Doc mot batch co gioi han theo company_id, tap ID tuy chon va keyset afterId.
     * Thu tu id tang dan tao cursor on dinh va tranh chi phi OFFSET tren bang lon.
     */
    private List<Map<String, Object>> loadRows(
            RequestContext context,
            ValidatedTarget target,
            Collection<Long> ids,
            Long afterId,
            int limit
    ) {
        StringBuilder sql = new StringBuilder("SELECT \"id\"");
        target.columns().forEach(column -> sql.append(", ").append(quoted(column)));
        sql.append(" FROM ").append(qualified(target.tableName()))
                .append(" WHERE \"company_id\" = :companyId");
        MapSqlParameterSource parameters = new MapSqlParameterSource()
                .addValue("companyId", context.getCompanyId())
                .addValue("rowLimit", limit);
        if (ids != null && !ids.isEmpty()) {
            sql.append(" AND \"id\" IN (:ids)");
            parameters.addValue("ids", ids);
        }
        if (afterId != null) {
            sql.append(" AND \"id\" > :afterId");
            parameters.addValue("afterId", afterId);
        }
        sql.append(" ORDER BY \"id\" LIMIT :rowLimit");
        return jdbcTemplate.queryForList(sql.toString(), parameters);
    }

    /**
     * Tao cau UPDATE optimistic cho dung danh sach cot da validate.
     * IS NOT DISTINCT FROM duoc dung de so sanh an toan ca truong hop NULL.
     */
    private String updateSql(ValidatedTarget target) {
        StringBuilder sql = new StringBuilder("UPDATE ").append(qualified(target.tableName())).append(" SET ");
        for (int index = 0; index < target.columns().size(); index++) {
            if (index > 0) {
                sql.append(", ");
            }
            String column = target.columns().get(index);
            sql.append(quoted(column)).append(" = :new_").append(column);
        }
        sql.append(" WHERE \"company_id\" = :companyId AND \"id\" = :id");
        target.columns().forEach(column -> sql.append(" AND ").append(quoted(column))
                .append(" IS NOT DISTINCT FROM :old_").append(column));
        return sql.toString();
    }

    /** Chuan hoa danh sach ID bat buoc cua API clean. */
    private Set<Long> normalizeRequiredIds(Set<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            throw new IllegalArgumentException("API clean bắt buộc danh sách ids đã được kiểm tra bằng API scan.");
        }
        return normalizeOptionalIds(ids);
    }

    /** Kiem tra gioi han batch, ID duong va giu thu tu de response de doi soat. */
    private Set<Long> normalizeOptionalIds(Set<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return Set.of();
        }
        if (ids.size() > MAX_CLEAN_IDS) {
            throw new IllegalArgumentException("Mỗi request chỉ hỗ trợ tối đa " + MAX_CLEAN_IDS + " IDs.");
        }
        LinkedHashSet<Long> normalized = new LinkedHashSet<>();
        for (Long id : ids) {
            if (id == null || id <= 0) {
                throw new IllegalArgumentException("ids chỉ được chứa số nguyên dương.");
            }
            normalized.add(id);
        }
        return normalized;
    }

    /** Chuan hoa, loai trung va chan cac cot dinh danh/tenant khong duoc phep sua. */
    private List<String> normalizeColumns(List<String> columns) {
        if (columns == null || columns.isEmpty()) {
            throw new IllegalArgumentException("columns không được để trống.");
        }
        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String column : columns) {
            String identifier = normalizeIdentifier(column, "column");
            if (RESERVED_COLUMNS.contains(identifier)) {
                throw new IllegalArgumentException("Không được phép xử lý cột định danh/tenant: " + identifier);
            }
            normalized.add(identifier);
        }
        if (normalized.size() > MAX_COLUMNS) {
            throw new IllegalArgumentException("Mỗi request chỉ hỗ trợ tối đa " + MAX_COLUMNS + " cột.");
        }
        return List.copyOf(normalized);
    }

    /** Ap dung page size mac dinh va gioi han toi da de bao ve database. */
    private int normalizeLimit(Integer requestedLimit) {
        int limit = requestedLimit == null ? DEFAULT_SCAN_LIMIT : requestedLimit;
        if (limit < 1 || limit > MAX_SCAN_LIMIT) {
            throw new IllegalArgumentException("limit phải từ 1 đến " + MAX_SCAN_LIMIT + ".");
        }
        return limit;
    }

    /** Kiem tra cursor keyset; gia tri 0 hop le de bat dau tu dau. */
    private Long normalizeAfterId(Long afterId) {
        if (afterId != null && afterId < 0) {
            throw new IllegalArgumentException("afterId không được âm.");
        }
        return afterId;
    }

    /** Tao Set read-only nhung van giu thu tu ID trong response. */
    private Set<Long> immutableOrderedSet(Collection<Long> values) {
        return Collections.unmodifiableSet(new LinkedHashSet<>(values));
    }

    /**
     * Chon cache client theo ten bang va chi evict cac ID da update thanh cong.
     * Neu Spring transaction dang active, callback chi chay sau commit de tranh xoa
     * cache khi database rollback.
     */
    private String scheduleCacheInvalidation(RequestContext context, String tableName, Set<Long> ids) {
        if (ids.isEmpty()) {
            return "NOT_REQUIRED";
        }
        Consumer<Set<Long>> remover = switch (tableName) {
            case "item" -> values -> itemClient.removeCache(context, values);
            case "site" -> values -> siteClient.removeCache(context, values);
            case "warehouse" -> values -> warehouseClient.removeCache(context, values);
            case "category" -> values -> categoryClient.removeCache(context, values);
            default -> null;
        };
        if (remover == null) {
            return "NOT_APPLICABLE";
        }

        Set<Long> immutableIds = Set.copyOf(ids);
        Runnable evict = () -> remover.accept(immutableIds);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            evict.run();
            return "COMPLETED";
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                evict.run();
            }
        });
        return "AFTER_COMMIT";
    }

    /** Kiem tra chuoi co chua ISO control code can loai bo hay khong. */
    static boolean hasInvalidCharacters(String value) {
        return value != null && value.codePoints().anyMatch(TextSanitizationMigrationService::isInvalidCodePoint);
    }

    /** Loai control code khong hop le, nhung giu TAB, LF, CR va Unicode hop le. */
    static String sanitize(String value) {
        if (value == null || !hasInvalidCharacters(value)) {
            return value;
        }
        StringBuilder sanitized = new StringBuilder(value.length());
        value.codePoints().filter(codePoint -> !isInvalidCodePoint(codePoint)).forEach(sanitized::appendCodePoint);
        return sanitized.toString();
    }

    /** Quy tac trung tam xac dinh mot code point co bi loai bo hay khong. */
    private static boolean isInvalidCodePoint(int codePoint) {
        return Character.isISOControl(codePoint) && codePoint != '\n' && codePoint != '\r' && codePoint != '\t';
    }

    /**
     * Tao preview cho mot o loi, gom gia tri truoc/sau, do dai, loai code point va vi tri.
     * Preview bi cat gioi han de response khong qua lon; clean van dung gia tri day du tu DB.
     */
    private TextSanitizationIssue toIssue(Long id, String column, String original) {
        String sanitized = sanitize(original);
        int[] codePoints = original.codePoints().toArray();
        List<InvalidCharacterDetail> details = new ArrayList<>();
        for (int position = 0; position < codePoints.length && details.size() < MAX_CHARACTER_DETAILS; position++) {
            int codePoint = codePoints[position];
            if (isInvalidCodePoint(codePoint)) {
                details.add(characterDetail(position, codePoint));
            }
        }
        long invalidCharacterCount = original.codePoints()
                .filter(TextSanitizationMigrationService::isInvalidCodePoint)
                .count();
        List<String> invalidCodePoints = original.codePoints()
                .filter(TextSanitizationMigrationService::isInvalidCodePoint)
                .mapToObj(codePoint -> String.format("U+%04X", codePoint))
                .distinct()
                .toList();
        boolean valueTruncated = codePoints.length > MAX_RESPONSE_VALUE_CODE_POINTS
                || sanitized.codePointCount(0, sanitized.length()) > MAX_RESPONSE_VALUE_CODE_POINTS;
        return TextSanitizationIssue.builder()
                .id(id)
                .column(column)
                .originalLength(codePoints.length)
                .sanitizedLength(sanitized.codePointCount(0, sanitized.length()))
                .originalValueEscaped(escapeForResponse(truncateByCodePoints(
                        original, MAX_RESPONSE_VALUE_CODE_POINTS)))
                .sanitizedValue(truncateByCodePoints(sanitized, MAX_RESPONSE_VALUE_CODE_POINTS))
                .valueTruncated(valueTruncated)
                .reason("Giá trị chứa Unicode control code không thuộc TAB/LF/CR; các code này không phải ký tự nội dung hợp lệ và có thể làm lỗi JDBC, JSON, tìm kiếm hoặc hiển thị.")
                .invalidCodePoints(invalidCodePoints)
                .invalidCharacters(List.copyOf(details))
                .invalidCharactersTruncated(invalidCharacterCount > MAX_CHARACTER_DETAILS)
                .build();
    }

    /** Phan loai mot control code va mo ta nguyen nhan/anh huong co the xay ra. */
    private InvalidCharacterDetail characterDetail(int position, int codePoint) {
        String type;
        String possibleCause;
        if (codePoint == 0) {
            type = "NULL_BYTE";
            possibleCause = "Thường do dữ liệu nguồn dùng chuỗi C-style, import file/binary hoặc ETL không loại byte NUL.";
        } else if (codePoint <= 0x1F) {
            type = "C0_CONTROL";
            possibleCause = "Thường do copy/paste, import Excel/CSV, thiết bị quét hoặc hệ thống nguồn chèn ký tự điều khiển C0.";
        } else if (codePoint == 0x7F) {
            type = "DELETE_CONTROL";
            possibleCause = "Thường là ký tự DEL còn sót từ dữ liệu terminal, file legacy hoặc chuyển đổi encoding.";
        } else {
            type = "C1_CONTROL";
            possibleCause = "Thường do nhầm encoding Windows-1252/ISO-8859-1 hoặc dữ liệu legacy chứa C1 control.";
        }
        String unicodeName = Character.getName(codePoint);
        return InvalidCharacterDetail.builder()
                .position(position)
                .codePoint(String.format("U+%04X", codePoint))
                .unicodeName(unicodeName == null ? "UNNAMED CONTROL" : unicodeName)
                .type(type)
                .escapedValue(String.format("\\u%04X", codePoint))
                .possibleCause(possibleCause)
                .impact("Có thể gây lỗi đọc/ghi text, serialize response, search/index hoặc hiển thị sai.")
                .remediation("REMOVE_CODE_POINT")
                .build();
    }

    /** Escape control code va ky tu xuong dong de gia tri goc hien thi an toan trong JSON. */
    private String escapeForResponse(String value) {
        StringBuilder escaped = new StringBuilder();
        value.codePoints().forEach(codePoint -> {
            if (isInvalidCodePoint(codePoint)) {
                escaped.append(String.format("\\u%04X", codePoint));
            } else if (codePoint == '\n') {
                escaped.append("\\n");
            } else if (codePoint == '\r') {
                escaped.append("\\r");
            } else if (codePoint == '\t') {
                escaped.append("\\t");
            } else {
                escaped.appendCodePoint(codePoint);
            }
        });
        return escaped.toString();
    }

    /** Cat chuoi theo Unicode code point, khong cat giua surrogate pair. */
    private String truncateByCodePoints(String value, int maxCodePoints) {
        int count = value.codePointCount(0, value.length());
        if (count <= maxCodePoints) {
            return value;
        }
        return value.substring(0, value.offsetByCodePoints(0, maxCodePoints)) + "...";
    }

    /** Chuan hoa identifier va chan ky tu co the tao SQL injection. */
    private static String normalizeIdentifier(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(fieldName + " không được để trống.");
        }
        String normalized = value.trim().toLowerCase(Locale.ROOT);
        if (!IDENTIFIER.matcher(normalized).matches()) {
            throw new IllegalArgumentException(fieldName + " không hợp lệ: " + value);
        }
        return normalized;
    }

    /** Xac nhan bang co cot he thong bat buoc. */
    private void requireColumn(Map<String, ColumnMetadata> metadata, String column) {
        if (!metadata.containsKey(column)) {
            throw new IllegalArgumentException(
                    "Bảng phải có cột " + column + " để bảo vệ định danh và tenant scope.");
        }
    }

    /** Chi cho phep cac kieu text co the xu ly truc tiep nhu String. */
    private boolean isTextColumn(ColumnMetadata metadata) {
        return metadata.dataType() != null
                && TEXT_TYPES.contains(metadata.dataType().toLowerCase(Locale.ROOT));
    }

    /** Tao ten bang day du schema.table sau khi identifier da duoc validate. */
    private String qualified(String tableName) {
        return quoted(schema) + "." + quoted(tableName);
    }

    /** Quote identifier theo cu phap PostgreSQL. */
    private String quoted(String identifier) {
        return "\"" + identifier + "\"";
    }

    /** Doc id dang Number va chuyen ve Long de dung chung cho cac bang. */
    private Long rowId(Map<String, Object> row) {
        Object value = row.get("id");
        if (!(value instanceof Number number)) {
            throw new IllegalStateException("Bảng migration phải có id kiểu số.");
        }
        return number.longValue();
    }

    /** Bao dam gia tri runtime khop metadata cot text da validate. */
    private String stringValue(Object value) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof String string)) {
            throw new IllegalStateException("Metadata và dữ liệu cột text không nhất quán.");
        }
        return string;
    }

    /** Metadata toi thieu cua mot cot doc tu information_schema. */
    private record ColumnMetadata(String name, String dataType, String tableType) {
    }

    /** Bang va danh sach cot da qua tat ca kiem tra an toan. */
    private record ValidatedTarget(String tableName, List<String> columns) {
    }

    /** Du lieu optimistic update cua mot ID va so o thuc su thay doi. */
    private record UpdateCandidate(Long id, MapSqlParameterSource parameters, int changedCells) {
    }
}
