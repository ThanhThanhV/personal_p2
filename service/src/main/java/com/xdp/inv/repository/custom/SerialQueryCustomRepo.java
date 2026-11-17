package com.xdp.inv.repository.custom;

import com.xdp.inv.dto.filter.SerialFilter;
import com.xdp.inv.dto.response.SerialByHeaderResponse;
import com.xdp.inv.dto.response.SerialSummaryResponse;
import com.xdp.inv.serial.domain.SerialLifecycleStatus;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.SerialState;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.TransactionType;
import lombok.AccessLevel;
import lombok.RequiredArgsConstructor;
import lombok.experimental.FieldDefaults;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.support.PageableExecutionUtils;
import org.springframework.stereotype.Repository;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;

/**
 * Truy van dong cho man hinh serial.
 * Chi them dieu kien khi filter co gia tri de database chon index phu hop.
 */
@Repository
@RequiredArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class SerialQueryCustomRepo {

    private static final String SUMMARY_LIFECYCLE_EXPRESSION = """
            CASE
                WHEN serial.state = :replacedState AND inventory.id IS NULL
                    THEN :replacedLifecycle
                WHEN serial.state = :cancelledState AND inventory.id IS NULL
                    THEN :cancelledLifecycle
                WHEN serial.state = :draftState AND inventory.id IS NULL
                     AND serial.source_transaction_id IS NULL
                    THEN :preRegisteredLifecycle
                WHEN serial.state = :draftState AND inventory.id IS NULL
                    THEN :pendingReceiptLifecycle
                WHEN serial.state = :activeState AND inventory.id IS NOT NULL AND EXISTS (
                    SELECT 1
                    FROM {db_schema}.serial_transaction reservation
                    WHERE reservation.company_id = serial.company_id
                      AND reservation.serial_id = serial.id
                      AND reservation.state = :draftState
                ) THEN :reservedLifecycle
                WHEN serial.state = :activeState AND inventory.id IS NOT NULL
                    THEN :inStockLifecycle
                WHEN serial.state = :activeState AND inventory.id IS NULL
                    THEN :outOfStockLifecycle
                ELSE :inconsistentLifecycle
            END
            """;

    private static final String FILTER_LIFECYCLE_EXPRESSION = """
            CASE
                WHEN serial.state = :replacedState AND inventory.id IS NULL
                    THEN :replacedLifecycle
                WHEN serial.state = :cancelledState AND inventory.id IS NULL
                    THEN :cancelledLifecycle
                WHEN serial.state = :draftState AND inventory.id IS NULL
                     AND serial.source_transaction_id IS NULL
                    THEN :preRegisteredLifecycle
                WHEN serial.state = :draftState AND inventory.id IS NULL
                    THEN :pendingReceiptLifecycle
                WHEN serial.state = :activeState AND inventory.id IS NOT NULL AND EXISTS (
                    SELECT 1
                    FROM {db_schema}.serial_transaction reservation
                    WHERE reservation.company_id = serial.company_id
                      AND reservation.serial_id = serial.id
                      AND reservation.state = :draftState
                ) THEN :reservedLifecycle
                WHEN serial.state = :activeState AND inventory.id IS NOT NULL
                    THEN :inStockLifecycle
                WHEN serial.state = :activeState AND inventory.id IS NULL AND (
                    SELECT latest_header.transaction
                    FROM {db_schema}.serial_transaction latest_history
                    JOIN {db_schema}.inv_header latest_header
                      ON latest_header.id = latest_history.header_id
                     AND latest_header.company_id = latest_history.company_id
                    WHERE latest_history.company_id = serial.company_id
                      AND latest_history.serial_id = serial.id
                      AND latest_history.state = :activeState
                    ORDER BY latest_history.create_date DESC NULLS LAST, latest_history.id DESC
                    LIMIT 1
                ) IN (:outboundTransactions) THEN :outOfStockLifecycle
                ELSE :inconsistentLifecycle
            END
            """;

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    private static final String SUMMARY_SELECT = """
            SELECT
                serial.id AS serial_id,
                serial.serial_code,
                serial.supplier_serial_code,
                serial.source_type,
                item.id AS item_id,
                item.code AS item_code,
                item.name AS item_name,
                lot.id AS lot_id,
                lot.code AS lot_code,
                site.id AS site_id,
                site.code AS site_code,
                site.name AS site_name,
                warehouse.id AS warehouse_id,
                warehouse.code AS warehouse_code,
                warehouse.name AS warehouse_name,
                location.id AS location_id,
                location.code AS location_code,
                location.name AS location_name,
                serial.state,
                """ + SUMMARY_LIFECYCLE_EXPRESSION + """
                 AS lifecycle_status,
                CASE WHEN inventory.id IS NOT NULL THEN TRUE ELSE FALSE END AS in_stock,
                CASE WHEN EXISTS (
                    SELECT 1
                    FROM {db_schema}.serial_transaction reservation
                    WHERE reservation.company_id = serial.company_id
                      AND reservation.serial_id = serial.id
                      AND reservation.state = :draftState
                ) THEN TRUE ELSE FALSE END AS reserved,
                serial.source_transaction_id
            """;
     */
    private static final String SUMMARY_SELECT = """
            SELECT
                serial.id AS serial_id,
                serial.serial_code,
                serial.supplier_serial_code,
                serial.source_type,
                serial.item_id AS item_id,
                lot.id AS lot_id,
                lot.code AS lot_code,
                inventory.site_id AS site_id,
                inventory.warehouse_id AS warehouse_id,
                inventory.location_id AS location_id,
                serial.state,
            """ + SUMMARY_LIFECYCLE_EXPRESSION + """
                 AS lifecycle_status,
                CASE WHEN inventory.id IS NOT NULL THEN TRUE ELSE FALSE END AS in_stock,
                CASE WHEN EXISTS (
                    SELECT 1
                    FROM {db_schema}.serial_transaction reservation
                    WHERE reservation.company_id = serial.company_id
                      AND reservation.serial_id = serial.id
                      AND reservation.state = :draftState
                ) THEN TRUE ELSE FALSE END AS reserved,
                serial.source_transaction_id
                """;

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    private static final String SUMMARY_FROM = """
            FROM {db_schema}.serial serial
            LEFT JOIN {db_schema}.serial_inventory inventory
                ON inventory.serial_id = serial.id
               AND inventory.company_id = serial.company_id
            LEFT JOIN {db_schema}.item item
                ON item.id = serial.item_id
               AND item.company_id = serial.company_id
            LEFT JOIN {db_schema}.warehouse warehouse
                ON warehouse.id = inventory.warehouse_id
               AND warehouse.company_id = serial.company_id
            LEFT JOIN {db_schema}.site site
                ON site.id = inventory.site_id
               AND site.company_id = serial.company_id
            LEFT JOIN {db_schema}.lot_master lot
                ON lot.id = inventory.lot_id
               AND lot.company_id = serial.company_id
            LEFT JOIN {db_schema}.warehouse_location location
                ON location.id = inventory.location_id
               AND location.company_id = serial.company_id
            """;
     */
    private static final String SUMMARY_FROM = """
            FROM {db_schema}.serial serial
            LEFT JOIN {db_schema}.serial_inventory inventory
                ON inventory.serial_id = serial.id
               AND inventory.company_id = serial.company_id
            LEFT JOIN {db_schema}.lot_master lot
                ON lot.id = inventory.lot_id
               AND lot.company_id = serial.company_id
            """;

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    private static final String HEADER_SELECT = """
            SELECT
                serial.id AS serial_id,
                serial.serial_code,
                serial.supplier_serial_code,
                serial.source_type,
                item.id AS item_id,
                item.code AS item_code,
                item.name AS item_name,
                lot.id AS lot_id,
                lot.code AS lot_code,
                site.id AS site_id,
                site.code AS site_code,
                site.name AS site_name,
                warehouse.id AS warehouse_id,
                warehouse.code AS warehouse_code,
                warehouse.name AS warehouse_name,
                history.location_id,
                location.code AS location_code,
                location.name AS location_name,
                history.to_site_id,
                to_site.code AS to_site_code,
                to_site.name AS to_site_name,
                history.to_warehouse_id,
                to_warehouse.code AS to_warehouse_code,
                to_warehouse.name AS to_warehouse_name,
                history.to_location_id,
                to_location.code AS to_location_code,
                to_location.name AS to_location_name,
                history.to_lot_id,
                to_lot.code AS to_lot_code,
                history.header_id,
                header.code AS header_code,
                header.transaction,
                header.trans_type,
                history.state AS history_state
            """;
     */
    private static final String HEADER_SELECT = """
            SELECT
                serial.id AS serial_id,
                serial.serial_code,
                serial.supplier_serial_code,
                serial.source_type,
                serial.item_id AS item_id,
                lot.id AS lot_id,
                lot.code AS lot_code,
                history.site_id AS site_id,
                history.warehouse_id AS warehouse_id,
                history.location_id,
                history.to_site_id,
                history.to_warehouse_id,
                history.to_location_id,
                history.to_lot_id,
                to_lot.code AS to_lot_code,
                history.header_id,
                header.code AS header_code,
                header.transaction,
                header.trans_type,
                history.state AS history_state
            """;

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    private static final String HEADER_FROM = """
            FROM {db_schema}.serial serial
            JOIN {db_schema}.serial_transaction history
                ON history.serial_id = serial.id
               AND history.company_id = serial.company_id
            JOIN {db_schema}.inv_header header
                ON header.id = history.header_id
               AND header.company_id = serial.company_id
            LEFT JOIN {db_schema}.item item
                ON item.id = serial.item_id
               AND item.company_id = serial.company_id
            LEFT JOIN {db_schema}.warehouse warehouse
                ON warehouse.id = history.warehouse_id
               AND warehouse.company_id = serial.company_id
            LEFT JOIN {db_schema}.site site
                ON site.id = history.site_id
               AND site.company_id = serial.company_id
            LEFT JOIN {db_schema}.lot_master lot
                ON lot.id = history.lot_id
               AND lot.company_id = serial.company_id
            LEFT JOIN {db_schema}.warehouse to_warehouse
                ON to_warehouse.id = history.to_warehouse_id
               AND to_warehouse.company_id = serial.company_id
            LEFT JOIN {db_schema}.site to_site
                ON to_site.id = history.to_site_id
               AND to_site.company_id = serial.company_id
            LEFT JOIN {db_schema}.lot_master to_lot
                ON to_lot.id = history.to_lot_id
               AND to_lot.company_id = serial.company_id
            LEFT JOIN {db_schema}.warehouse_location location
                ON location.id = history.location_id
               AND location.company_id = serial.company_id
            LEFT JOIN {db_schema}.warehouse_location to_location
                ON to_location.id = history.to_location_id
               AND to_location.company_id = serial.company_id
            """;
     */
    private static final String HEADER_FROM = """
            FROM {db_schema}.serial serial
            JOIN {db_schema}.serial_transaction history
                ON history.serial_id = serial.id
               AND history.company_id = serial.company_id
            JOIN {db_schema}.inv_header header
                ON header.id = history.header_id
               AND header.company_id = serial.company_id
            LEFT JOIN {db_schema}.lot_master lot
                ON lot.id = history.lot_id
               AND lot.company_id = serial.company_id
            LEFT JOIN {db_schema}.lot_master to_lot
                ON to_lot.id = history.to_lot_id
               AND to_lot.company_id = serial.company_id
            """;

    private static final String HEADER_COUNT_FROM = """
            FROM {db_schema}.serial serial
            JOIN {db_schema}.serial_transaction history
                ON history.serial_id = serial.id
               AND history.company_id = serial.company_id
            JOIN {db_schema}.inv_header header
                ON header.id = history.header_id
               AND header.company_id = serial.company_id
            """;

    @Value("${DB_SCHEMA:scm_inv_service}")
    String dbSchema;

    final NamedParameterJdbcTemplate jdbcTemplate;

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    public Page<SerialSummaryResponse> search(Long companyId, SerialFilter filter, Pageable pageable) {
        SerialQueryParts parts = queryParts(companyId);
        appendSummaryFilters(parts, filter);
        String dataSql = sql(SUMMARY_SELECT + SUMMARY_FROM + parts.where
                + " ORDER BY serial.create_date DESC, serial.id DESC");
        String countSql = sql("SELECT COUNT(serial.id) " + summaryCountFrom(filter) + parts.where);
        return executePage(dataSql, countSql, parts.parameters, pageable, this::mapSummary);
    }
     */
    public Page<SerialSummaryResponse> search(Long companyId, SerialFilter filter, Pageable pageable) {
        SerialQueryParts parts = queryParts(companyId);
        appendSummaryFilters(parts, filter);
        String dataSql = sql(SUMMARY_SELECT + SUMMARY_FROM + parts.where
                + " ORDER BY serial.create_date DESC, serial.id DESC");
        String countSql = sql("SELECT COUNT(serial.id) " + summaryCountFrom(filter) + parts.where);
        return executePage(dataSql, countSql, parts.parameters, pageable, this::mapSummary);
    }

    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    public Page<SerialByHeaderResponse> searchByHeader(
            Long companyId,
            SerialFilter filter,
            Pageable pageable
    ) {
        SerialQueryParts parts = queryParts(companyId);
        appendHeaderFilters(parts, filter);
        String dataSql = sql(HEADER_SELECT + HEADER_FROM + parts.where
                + " ORDER BY serial.create_date DESC, serial.id DESC, "
                + "history.create_date DESC, history.id DESC");
        String countSql = sql("SELECT COUNT(history.id) " + HEADER_COUNT_FROM + parts.where);
        return executePage(dataSql, countSql, parts.parameters, pageable, this::mapByHeader);
    }
     */
    public Page<SerialByHeaderResponse> searchByHeader(
            Long companyId,
            SerialFilter filter,
            Pageable pageable
    ) {
        SerialQueryParts parts = queryParts(companyId);
        appendHeaderFilters(parts, filter);
        String dataSql = sql(HEADER_SELECT + HEADER_FROM + parts.where
                + " ORDER BY serial.create_date DESC, serial.id DESC, "
                + "history.create_date DESC, history.id DESC");
        String countSql = sql("SELECT COUNT(history.id) " + HEADER_COUNT_FROM + parts.where);
        return executePage(dataSql, countSql, parts.parameters, pageable, this::mapByHeader);
    }

    /** Xuat toan bo ket qua theo filter, khong chay count query. */
    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    public List<SerialSummaryResponse> export(Long companyId, SerialFilter filter) {
        SerialQueryParts parts = queryParts(companyId);
        appendSummaryFilters(parts, filter);
        String dataSql = sql(SUMMARY_SELECT + SUMMARY_FROM + parts.where
                + " ORDER BY serial.create_date DESC, serial.id DESC");
        return jdbcTemplate.query(dataSql, parts.parameters, this::mapSummary);
    }
     */
    public List<SerialSummaryResponse> export(Long companyId, SerialFilter filter) {
        SerialQueryParts parts = queryParts(companyId);
        appendSummaryFilters(parts, filter);
        String dataSql = sql(SUMMARY_SELECT + SUMMARY_FROM + parts.where
                + " ORDER BY serial.create_date DESC, serial.id DESC");
        return jdbcTemplate.query(dataSql, parts.parameters, this::mapSummary);
    }

    /** Xuat lich su theo chung tu voi cung bo loc cua man hinh. */
    /** Giai đoạn 2: bản cũ JOIN danh mục, lưu để đối chiếu khi chuyển sang MD.
    public List<SerialByHeaderResponse> exportByHeader(Long companyId, SerialFilter filter) {
        SerialQueryParts parts = queryParts(companyId);
        appendHeaderFilters(parts, filter);
        String dataSql = sql(HEADER_SELECT + HEADER_FROM + parts.where
                + " ORDER BY serial.create_date DESC, serial.id DESC, "
                + "history.create_date DESC, history.id DESC");
        return jdbcTemplate.query(dataSql, parts.parameters, this::mapByHeader);
    }
     */
    public List<SerialByHeaderResponse> exportByHeader(Long companyId, SerialFilter filter) {
        SerialQueryParts parts = queryParts(companyId);
        appendHeaderFilters(parts, filter);
        String dataSql = sql(HEADER_SELECT + HEADER_FROM + parts.where
                + " ORDER BY serial.create_date DESC, serial.id DESC, "
                + "history.create_date DESC, history.id DESC");
        return jdbcTemplate.query(dataSql, parts.parameters, this::mapByHeader);
    }

    /** Keyword chi tim ma chinh; cac chieu kho dung filter ID de tranh OR rong. */
    private void appendSummaryFilters(SerialQueryParts parts, SerialFilter filter) {
        appendKeyword(parts, filter.getKeyword(), false);
        appendIn(parts, "serial.id", "serialIds", filter.getSerialIds());
        appendIn(parts, "serial.state", "states", filter.getStates());
        appendIn(parts, "serial.source_type", "sourceTypes", filter.getSourceTypes());
        appendIn(parts, FILTER_LIFECYCLE_EXPRESSION,
                "lifecycleStatuses", filter.getLifecycleStatuses());
        appendIn(parts, "serial.item_id", "itemIds", filter.getItemIds());
        appendIn(parts, "inventory.lot_id", "lotIds", filter.getLotIds());
        appendIn(parts, "inventory.site_id", "siteIds", filter.getSiteIds());
        appendIn(parts, "inventory.warehouse_id", "warehouseIds", filter.getWarehouseIds());
        appendIn(parts, "inventory.location_id", "locationIds", filter.getLocationIds());
        appendNullPresence(parts, "inventory.id", filter.getInStock());
        appendReservationPresence(parts, filter.getReserved());
    }

    private void appendHeaderFilters(SerialQueryParts parts, SerialFilter filter) {
        appendKeyword(parts, filter.getKeyword(), true);
        appendIn(parts, "serial.id", "serialIds", filter.getSerialIds());
        appendIn(parts, "history.transaction_id", "transactionIds", filter.getTransactionIds());
        appendEquals(parts, "history.header_id", "headerId", filter.getHeaderId());
        appendIn(parts, "serial.state", "states", filter.getStates());
        appendIn(parts, "serial.source_type", "sourceTypes", filter.getSourceTypes());
        appendIn(parts, "serial.item_id", "itemIds", filter.getItemIds());
        appendSourceOrTargetIn(parts, "history.lot_id", "history.to_lot_id",
                "lotIds", filter.getLotIds());
        appendSourceOrTargetIn(parts, "history.site_id", "history.to_site_id",
                "siteIds", filter.getSiteIds());
        appendSourceOrTargetIn(parts, "history.warehouse_id", "history.to_warehouse_id",
                "warehouseIds", filter.getWarehouseIds());
        appendSourceOrTargetIn(parts, "history.location_id", "history.to_location_id",
                "locationIds", filter.getLocationIds());
        appendCurrentInventoryPresence(parts, filter.getInStock());
        appendReservationPresence(parts, filter.getReserved());
        appendIn(parts, "header.transaction", "transactions", filter.getTransactions());
        appendIn(parts, "header.trans_type", "transTypes", filter.getTransTypes());
        appendIn(parts, "history.state", "historyStates", filter.getHistoryStates());
        appendIn(parts, "header.status", "headerStatuses", filter.getHeaderStatuses());
        appendRange(parts, "header.trans_date", "fromDate", filter.getFromDate(), ">=");
        appendRange(parts, "header.trans_date", "toDate", filter.getToDate(), "<=");
    }

    /** Count chi join ton hien tai khi filter thuc su tham chieu bang nay. */
    private String summaryCountFrom(SerialFilter filter) {
        StringBuilder from = new StringBuilder(" FROM {db_schema}.serial serial");
        if (needsSummaryInventory(filter)) {
            from.append(" LEFT JOIN {db_schema}.serial_inventory inventory")
                    .append(" ON inventory.serial_id = serial.id")
                    .append(" AND inventory.company_id = serial.company_id");
        }
        return from.toString();
    }

    private boolean needsSummaryInventory(SerialFilter filter) {
        return filter.getInStock() != null
                || !filter.getLifecycleStatuses().isEmpty()
                || !filter.getLotIds().isEmpty()
                || !filter.getSiteIds().isEmpty()
                || !filter.getWarehouseIds().isEmpty()
                || !filter.getLocationIds().isEmpty();
    }

    private void appendKeyword(SerialQueryParts parts, String keyword, boolean includeHeaderCode) {
        if (keyword == null) {
            return;
        }
        StringBuilder predicate = new StringBuilder(" AND (")
                .append("LOWER(serial.serial_code) LIKE :keyword ESCAPE '!' ")
                .append("OR LOWER(serial.supplier_serial_code) LIKE :keyword ESCAPE '!' ")
                .append("OR LOWER(serial.item_code) LIKE :keyword ESCAPE '!'");
        if (includeHeaderCode) {
            predicate.append(" OR LOWER(header.code) LIKE :keyword ESCAPE '!'");
        }
        parts.where.append(predicate).append(')');
        parts.parameters.addValue("keyword", containsPattern(keyword));
    }

    private void appendEquals(SerialQueryParts parts, String expression, String parameter, Object value) {
        if (value == null) {
            return;
        }
        parts.where.append(" AND ").append(expression).append(" = :").append(parameter);
        parts.parameters.addValue(parameter, value);
    }

    private void appendIn(SerialQueryParts parts, String expression, String parameter, List<?> values) {
        if (values == null || values.isEmpty()) {
            return;
        }
        parts.where.append(" AND ").append(expression).append(" IN (:").append(parameter).append(')');
        parts.parameters.addValue(parameter, values);
    }

    private void appendSourceOrTargetIn(
            SerialQueryParts parts,
            String sourceExpression,
            String targetExpression,
            String parameter,
            List<Long> values
    ) {
        if (values == null || values.isEmpty()) {
            return;
        }
        parts.where.append(" AND (").append(sourceExpression).append(" IN (:").append(parameter)
                .append(") OR ").append(targetExpression).append(" IN (:").append(parameter)
                .append("))");
        parts.parameters.addValue(parameter, values);
    }

    private void appendNullPresence(SerialQueryParts parts, String expression, Boolean present) {
        if (present == null) {
            return;
        }
        parts.where.append(" AND ").append(expression)
                .append(Boolean.TRUE.equals(present) ? " IS NOT NULL" : " IS NULL");
    }

    /** Dung EXISTS de mot serial co nhieu history DRAFT van chi tra mot dong. */
    private void appendReservationPresence(SerialQueryParts parts, Boolean present) {
        if (present == null) {
            return;
        }
        parts.where.append(Boolean.TRUE.equals(present) ? " AND EXISTS (" : " AND NOT EXISTS (")
                .append("SELECT 1 FROM {db_schema}.serial_transaction reservation ")
                .append("WHERE reservation.company_id = serial.company_id ")
                .append("AND reservation.serial_id = serial.id ")
                .append("AND reservation.state = :draftState)");
    }

    private void appendCurrentInventoryPresence(SerialQueryParts parts, Boolean present) {
        if (present == null) {
            return;
        }
        parts.where.append(Boolean.TRUE.equals(present) ? " AND EXISTS (" : " AND NOT EXISTS (")
                .append("SELECT 1 FROM {db_schema}.serial_inventory current_inventory ")
                .append("WHERE current_inventory.company_id = serial.company_id ")
                .append("AND current_inventory.serial_id = serial.id)");
    }

    private void appendRange(
            SerialQueryParts parts,
            String expression,
            String parameter,
            Object value,
            String operator
    ) {
        if (value == null) {
            return;
        }
        parts.where.append(" AND ").append(expression).append(' ').append(operator)
                .append(" :").append(parameter);
        parts.parameters.addValue(parameter, value);
    }

    private String containsPattern(String keyword) {
        String escaped = keyword.toLowerCase(Locale.ROOT)
                .replace("!", "!!")
                .replace("%", "!%")
                .replace("_", "!_");
        return "%" + escaped + "%";
    }

    private <T> Page<T> executePage(
            String dataSql,
            String countSql,
            MapSqlParameterSource parameters,
            Pageable pageable,
            RowMapper<T> rowMapper
    ) {
        String pagedSql = dataSql;
        if (pageable.isPaged()) {
            pagedSql += " LIMIT :pageSize OFFSET :pageOffset";
            parameters.addValue("pageSize", pageable.getPageSize());
            parameters.addValue("pageOffset", pageable.getOffset());
        }
        List<T> content = jdbcTemplate.query(pagedSql, parameters, rowMapper);
        if (pageable.isUnpaged()) {
            return new PageImpl<>(content);
        }
        return PageableExecutionUtils.getPage(content, pageable,
                () -> jdbcTemplate.queryForObject(countSql, parameters, Long.class));
    }

    private SerialSummaryResponse mapSummary(ResultSet rs, int rowNum) throws SQLException {
        return SerialSummaryResponse.builder()
                .id(nullableLong(rs, "serial_id"))
                .serialCode(rs.getString("serial_code"))
                .supplierSerialCode(rs.getString("supplier_serial_code"))
                .sourceType(rs.getString("source_type"))
                .itemId(nullableLong(rs, "item_id"))
                .lotId(nullableLong(rs, "lot_id"))
                .lotCode(rs.getString("lot_code"))
                .siteId(nullableLong(rs, "site_id"))
                .warehouseId(nullableLong(rs, "warehouse_id"))
                .locationId(nullableLong(rs, "location_id"))
                .state(rs.getString("state"))
                .lifecycleStatus(rs.getString("lifecycle_status"))
                .inStock(rs.getBoolean("in_stock"))
                .reserved(rs.getBoolean("reserved"))
                .sourceTransactionId(nullableLong(rs, "source_transaction_id"))
                .build();
    }

    private SerialByHeaderResponse mapByHeader(ResultSet rs, int rowNum) throws SQLException {
        return SerialByHeaderResponse.builder()
                .id(nullableLong(rs, "serial_id"))
                .serialCode(rs.getString("serial_code"))
                .supplierSerialCode(rs.getString("supplier_serial_code"))
                .sourceType(rs.getString("source_type"))
                .itemId(nullableLong(rs, "item_id"))
                .lotId(nullableLong(rs, "lot_id"))
                .lotCode(rs.getString("lot_code"))
                .siteId(nullableLong(rs, "site_id"))
                .warehouseId(nullableLong(rs, "warehouse_id"))
                .locationId(nullableLong(rs, "location_id"))
                .toSiteId(nullableLong(rs, "to_site_id"))
                .toWarehouseId(nullableLong(rs, "to_warehouse_id"))
                .toLocationId(nullableLong(rs, "to_location_id"))
                .toLotId(nullableLong(rs, "to_lot_id"))
                .toLotCode(rs.getString("to_lot_code"))
                .headerId(nullableLong(rs, "header_id"))
                .headerCode(rs.getString("header_code"))
                .transaction(rs.getString("transaction"))
                .transType(rs.getString("trans_type"))
                .historyState(rs.getString("history_state"))
                .build();
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        Number value = (Number) rs.getObject(column);
        return value != null ? value.longValue() : null;
    }

    private SerialQueryParts queryParts(Long companyId) {
        SerialQueryParts parts = new SerialQueryParts();
        parts.parameters
                .addValue("companyId", companyId)
                .addValue("draftState", SerialState.DRAFT.getValue())
                .addValue("activeState", SerialState.ACTIVE.getValue())
                .addValue("replacedState", SerialState.REPLACED.getValue())
                .addValue("cancelledState", SerialState.CANCELLED.getValue())
                .addValue("preRegisteredLifecycle", SerialLifecycleStatus.PRE_REGISTERED.name())
                .addValue("pendingReceiptLifecycle", SerialLifecycleStatus.PENDING_RECEIPT.name())
                .addValue("reservedLifecycle", SerialLifecycleStatus.RESERVED.name())
                .addValue("inStockLifecycle", SerialLifecycleStatus.IN_STOCK.name())
                .addValue("outOfStockLifecycle", SerialLifecycleStatus.OUT_OF_STOCK.name())
                .addValue("replacedLifecycle", SerialLifecycleStatus.REPLACED.name())
                .addValue("cancelledLifecycle", SerialLifecycleStatus.CANCELLED.name())
                .addValue("inconsistentLifecycle", SerialLifecycleStatus.INCONSISTENT.name())
                .addValue("outboundTransactions", List.of(
                        TransactionType.GI.getValue(), TransactionType.ADJ_OUT.getValue()));
        return parts;
    }

    private String sql(String value) {
        return value.replace("{db_schema}", dbSchema);
    }

}
