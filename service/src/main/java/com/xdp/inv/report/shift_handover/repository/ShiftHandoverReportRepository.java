package com.xdp.inv.report.shift_handover.repository;

import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportRequest;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportRow;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportSort;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportTotal;
import com.xdp.inv.report.shift_handover.record.ShiftHandoverReportMetadata;
import com.xdp.inv.report.shift_handover.record.ShiftHandoverReportDataset;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

// Một SQL tạo nguồn → chi tiết → lọc → tổng → trang trong cùng lần đọc dữ liệu.
// Ví dụ 23 dòng, page=3/size=10: content rỗng nhưng metadata vẫn totalElements=23.
@Repository
@RequiredArgsConstructor
@Slf4j
public class ShiftHandoverReportRepository {

    public static final String SQL_RESOURCE = "report/shift_handover/sql/shift_handover_report.sql";
    private static final String REPORT_SQL = load(SQL_RESOURCE);
    /** private static final String LOCATION_SQL = load("report/shift_handover/sql/shift_handover_locations.sql"); */
    private final NamedParameterJdbcTemplate jdbc;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema;

    @Transactional(readOnly = true)
    /** Giai đoạn 2: phiên bản đọc danh mục Kho.
    public ShiftHandoverReportDataset search(
            Long companyId,
            ShiftHandoverReportRequest request,
            int page,
            int size,
            ShiftHandoverReportSort sort,
            String direction
    ) {
        List<ShiftHandoverReportMetadata> result;
        try {
            result = jdbc.query(
                    REPORT_SQL.replace("{schema}", schema),
                    parameters(companyId, request, page, size, sort, direction),
                    this::map
            );
        } catch (DataAccessException exception) {
            log.error("Shift handover search failed: companyId={}, schema={}, fromDate={}, toDate={}, "
                            + "page={}, size={}, sort={}, direction={}, sqlResource={}, sqlHash={}",
                    companyId, schema, request.getFromDate(), request.getToDate(), page, size, sort,
                    direction, SQL_RESOURCE, Integer.toHexString(REPORT_SQL.hashCode()));
            logDatabaseFailure("search", exception);
            throw reportFailure(ValidationCode.shift_handover_report_query_failed, exception);
        }

        // SQL luôn trả một dòng tổng, kể cả trang rỗng. Thiếu dòng này là lỗi nguồn/query.
        if (result.isEmpty()) {
            throw new BusinessException(ValidationCode.shift_handover_report_totals_missing);
        }
        ShiftHandoverReportMetadata metadata = result.getFirst();
        List<ShiftHandoverReportRow> rows = result.stream()
                .map(ShiftHandoverReportMetadata::row)
                .filter(Objects::nonNull)
                .toList();
        return new ShiftHandoverReportDataset(rows, metadata.totalElements(), metadata.totals());
    }
    */

    public ShiftHandoverReportDataset search(
            Long companyId,
            ShiftHandoverReportRequest request,
            int page,
            int size,
            ShiftHandoverReportSort sort,
            String direction,
            String catalog
    ) {
        List<ShiftHandoverReportMetadata> result;
        try {
            result = jdbc.query(
                    REPORT_SQL.replace("{schema}", schema),
                    parameters(companyId, request, page, size, sort, direction).addValue("catalog", catalog),
                    this::map
            );
        } catch (DataAccessException exception) {
            log.error("Shift handover search failed: companyId={}, schema={}, fromDate={}, toDate={}, "
                            + "page={}, size={}, sort={}, direction={}, sqlResource={}, sqlHash={}",
                    companyId, schema, request.getFromDate(), request.getToDate(), page, size, sort,
                    direction, SQL_RESOURCE, Integer.toHexString(REPORT_SQL.hashCode()));
            logDatabaseFailure("search", exception);
            throw reportFailure(ValidationCode.shift_handover_report_query_failed, exception);
        }

        // SQL luôn trả một dòng tổng, kể cả trang rỗng. Thiếu dòng này là lỗi nguồn/query.
        if (result.isEmpty()) {
            throw new BusinessException(ValidationCode.shift_handover_report_totals_missing);
        }
        ShiftHandoverReportMetadata metadata = result.getFirst();
        List<ShiftHandoverReportRow> rows = result.stream()
                .map(ShiftHandoverReportMetadata::row)
                .filter(Objects::nonNull)
                .toList();
        return new ShiftHandoverReportDataset(rows, metadata.totalElements(), metadata.totals());
    }

    /** Giai đoạn 2: cây vị trí được nạp qua SDK MD.
    // Đọc cây vị trí một lần cho các kho của trang, giữ phạm vi công ty ở SQL.
    @Transactional(readOnly = true)
    public List<ShiftHandoverReportLocationNode> locations(Long companyId, Set<Long> warehouseIds) {
        if (warehouseIds.isEmpty()) {
            return List.of();
        }

        var parameters = new MapSqlParameterSource()
                .addValue("companyId", companyId)
                .addValue("warehouseIds", warehouseIds);
        try {
            return jdbc.query(
                    LOCATION_SQL.replace("{schema}", schema),
                    parameters,
                    (resultSet, index) -> new ShiftHandoverReportLocationNode(
                            resultSet.getLong("id"),
                            resultSet.getLong("warehouse_id"),
                            nullableLong(resultSet, "parent_id"),
                            resultSet.getString("code"),
                            resultSet.getString("name"),
                            resultSet.getString("type")
                    )
            );
        } catch (DataAccessException exception) {
            log.error("Shift handover locations failed: companyId={}, schema={}, warehouseCount={}",
                    companyId, schema, warehouseIds.size());
            logDatabaseFailure("locations", exception);
            throw reportFailure(ValidationCode.shift_handover_report_query_failed, exception);
        }
    }
    */

    /** Phạm vi MD trước định giá/phân trang; không lọc vị trí trước phân bổ tiền transaction. */
    @Transactional(readOnly = true)
    public List<Object[]> findDimensions(Long companyId, ShiftHandoverReportRequest request) {
        if (!schema.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("Invalid inventory schema");
        }
        String sql = """
                SELECT DISTINCT item_id, site_id, warehouse_id, location_id FROM (
                    SELECT it.item_id, COALESCE(lt.site_id, it.site_id) site_id,
                        COALESCE(lt.warehouse_id, it.warehouse_id) warehouse_id,
                        CASE WHEN lt.id IS NOT NULL THEN lt.location_id ELSE it.location_id END location_id
                    FROM {schema}.inv_header h
                    JOIN {schema}.inv_transaction it ON it.company_id = h.company_id AND it.inv_header_id = h.id AND it.status = 1
                    LEFT JOIN {schema}.lot_transaction lt ON lt.company_id = h.company_id
                        AND lt.inv_header_id = h.id AND lt.inv_transaction_id = it.id AND lt.status IN (1, 5)
                    WHERE h.company_id = :companyId AND h.status = 1 AND h.transaction IN ('GR', 'GI', 'ADJ-IN', 'ADJ-OUT')
                        AND h.trans_date >= :fromDate AND h.trans_date < :toDate
                    UNION
                    SELECT lt.item_id, lt.site_id, lt.warehouse_id, lt.location_id
                    FROM {schema}.inv_header h
                    JOIN {schema}.lot_transaction lt ON lt.company_id = h.company_id AND lt.inv_header_id = h.id
                        AND lt.status IN (1, 5) AND UPPER(lt.ref_type) IN ('SOURCE', 'TARGET')
                    WHERE h.company_id = :companyId AND h.status = 1 AND h.transaction = 'TRANSFER'
                        AND h.trans_date >= :fromDate AND h.trans_date < :toDate
                    UNION
                    SELECT lh.item_id, lh.site_id, lh.warehouse_id, lh.location_id
                    FROM {schema}.inv_header h
                    JOIN {schema}.lot_history lh ON lh.company_id = h.company_id AND lh.inv_header_id = h.id AND lh.status = 1
                        AND lh.action IN ('SPLIT', 'MERGE') AND lh.command IN ('INCREASE', 'DECREASE')
                    WHERE h.company_id = :companyId AND h.status = 1
                        AND COALESCE(lh.create_date, lh.trans_date) >= :fromDate
                        AND COALESCE(lh.create_date, lh.trans_date) < :toDate
                ) source
                """.replace("{schema}", schema);
        MapSqlParameterSource values = new MapSqlParameterSource().addValue("companyId", companyId)
                .addValue("fromDate", Timestamp.from(request.getFromDate())).addValue("toDate", Timestamp.from(request.getToDate()));
        try {
            return jdbc.query(sql, values, (rs, index) -> new Object[]{nullableLong(rs, "item_id"), nullableLong(rs, "site_id"),
                    nullableLong(rs, "warehouse_id"), nullableLong(rs, "location_id")});
        } catch (DataAccessException exception) {
            logDatabaseFailure("dimensions", exception);
            throw reportFailure(ValidationCode.shift_handover_report_query_failed, exception);
        }
    }

    private MapSqlParameterSource parameters(
            Long companyId,
            ShiftHandoverReportRequest request,
            int page,
            int size,
            ShiftHandoverReportSort sort,
            String direction
    ) {
        var params = new MapSqlParameterSource()
                .addValue("companyId", companyId)
                .addValue("fromDate", Timestamp.from(request.getFromDate()))
                .addValue("toDate", Timestamp.from(request.getToDate()))
                .addValue("canceled", request.getCanceled())
                .addValue("keyword", keywordPattern(request.getKeyword()))
                .addValue("sort", sort.name())
                .addValue("direction", direction)
                .addValue("limit", size)
                .addValue("offset", (long) page * size);

        params.addValue("siteIds", ReportFilterUtils.ids(request.getSiteIds()));
        params.addValue("warehouseIds", ReportFilterUtils.ids(request.getWarehouseIds()));
        params.addValue("locationIds", ReportFilterUtils.ids(request.getLocationIds()));
        params.addValue("itemIds", ReportFilterUtils.ids(request.getItemIds()));
        params.addValue("siteCodes", ReportFilterUtils.upperText(request.getSiteCodes()));
        params.addValue("warehouseCodes", ReportFilterUtils.upperText(request.getWarehouseCodes()));
        params.addValue("locationCodes", ReportFilterUtils.upperText(request.getLocationCodes()));
        params.addValue("itemCodes", ReportFilterUtils.upperText(request.getItemCodes()));
        params.addValue("lotCodes", ReportFilterUtils.upperText(request.getLotCodes()));
        params.addValue("transactions", ReportFilterUtils.upperText(request.getTransactions()));
        params.addValue("adjustmentTypes", ReportFilterUtils.upperText(request.getAdjustmentTypes()));
        params.addValue("transactionCodes", ReportFilterUtils.upperText(request.getTransactionCodes()));
        params.addValue("prdOrdCodes", ReportFilterUtils.upperText(request.getPrdOrdCodes()));
        params.addValue("refHeaderCodes", ReportFilterUtils.upperText(request.getRefHeaderCodes()));
        params.addValue("units", ReportFilterUtils.upperText(request.getUnits()));
        params.addValue("creatorIds", ReportFilterUtils.text(request.getCreatorIds()));
        params.addValue("zoneIds", ReportFilterUtils.ids(request.getZoneIds()));
        params.addValue("zoneCodes", ReportFilterUtils.upperText(request.getZoneCodes()));
        params.addValue("rackIds", ReportFilterUtils.ids(request.getRackIds()));
        params.addValue("rackCodes", ReportFilterUtils.upperText(request.getRackCodes()));
        params.addValue("rowIds", ReportFilterUtils.ids(request.getRowIds()));
        params.addValue("rowCodes", ReportFilterUtils.upperText(request.getRowCodes()));
        params.addValue("cellIds", ReportFilterUtils.ids(request.getCellIds()));
        params.addValue("cellCodes", ReportFilterUtils.upperText(request.getCellCodes()));
        params.addValue("statuses", request.getStatuses() == null || request.getStatuses().isEmpty()
                ? List.of(-1) : request.getStatuses());
        return params;
    }

    // Map nullable metadata riêng: LEFT JOIN page rỗng không được sinh một dòng giả ID=0.
    private ShiftHandoverReportMetadata map(ResultSet rs, int index) throws SQLException {
        ShiftHandoverReportTotal totals = mapTotals(rs);
        long totalElements = rs.getLong("report_total_elements");
        if (nullableLong(rs, "movement_id") == null) {
            return new ShiftHandoverReportMetadata(null, totalElements, totals);
        }
        return new ShiftHandoverReportMetadata(mapRow(rs), totalElements, totals);
    }

    private ShiftHandoverReportTotal mapTotals(ResultSet rs) throws SQLException {
        return new ShiftHandoverReportTotal(
                rs.getBigDecimal("report_quantity"),
                rs.getBigDecimal("report_increase_quantity"),
                rs.getBigDecimal("report_decrease_quantity"),
                rs.getBigDecimal("report_amount"),
                rs.getBigDecimal("report_inventory_amount"),
                rs.getBigDecimal("report_cost_variance_amount"),
                rs.getString("report_unit"),
                rs.getBoolean("report_mixed_units")
        );
    }

    /** Giai đoạn 2: phiên bản đọc danh mục Kho.
    private ShiftHandoverReportRow mapRow(ResultSet rs) throws SQLException {
        var row = new ShiftHandoverReportRow();
        row.setRowKey(rs.getString("row_key"));
        row.setLotTransactionId(nullableLong(rs, "lot_transaction_id"));
        row.setLotHistoryId(nullableLong(rs, "lot_history_id"));
        row.setNo(nullableLong(rs, "no"));
        row.setMovementId(nullableLong(rs, "movement_id"));
        row.setMovementSource(rs.getString("movement_source"));

        row.setHeaderId(nullableLong(rs, "header_id"));
        row.setHeaderCode(rs.getString("header_code"));
        row.setInvTransactionId(nullableLong(rs, "inv_transaction_id"));
        row.setInvTransactionCode(rs.getString("inv_transaction_code"));

        row.setSiteId(nullableLong(rs, "site_id"));
        row.setSiteCode(rs.getString("site_code"));
        row.setSiteName(rs.getString("site_name"));
        row.setWarehouseId(nullableLong(rs, "warehouse_id"));
        row.setWarehouseCode(rs.getString("warehouse_code"));
        row.setWarehouse(rs.getString("warehouse"));
        row.setWarehouseName(rs.getString("warehouse"));
        row.setStatus(rs.getObject("status", Integer.class));
        row.setZoneId(nullableLong(rs, "zone_id"));
        row.setZoneCode(rs.getString("zone_code"));
        row.setZoneName(rs.getString("zone_name"));
        row.setRackId(nullableLong(rs, "rack_id"));
        row.setRackCode(rs.getString("rack_code"));
        row.setRackName(rs.getString("rack_name"));
        row.setRowId(nullableLong(rs, "row_id"));
        row.setRowCode(rs.getString("row_code"));
        row.setRowName(rs.getString("row_name"));
        row.setCellId(row.getRowId());
        row.setCellCode(row.getRowCode());
        row.setCellName(row.getRowName());
        row.setZone(row.getZoneName());
        row.setRack(row.getRackName());
        row.setCell(row.getRowName());

        row.setLocationId(nullableLong(rs, "location_id"));
        row.setLocationCode(rs.getString("location_code"));
        row.setLocationName(rs.getString("location_name"));
        row.setLocationPath(rs.getString("location_path"));

        row.setCreateBy(rs.getString("create_by"));

        row.setItemId(nullableLong(rs, "item_id"));
        row.setItemCode(rs.getString("item_code"));
        row.setItemName(rs.getString("item_name"));
        row.setUnit(rs.getString("unit"));

        row.setDocumentNumber(rs.getString("document_number"));
        row.setTransactionCode(rs.getString("transaction_code"));
        row.setTransaction(rs.getString("transaction"));
        row.setTransactionType(rs.getString("transaction_type"));
        row.setDirection(rs.getString("direction"));
        row.setTransDate(rs.getTimestamp("trans_date").toInstant());

        row.setLotId(nullableLong(rs, "lot_id"));
        row.setLotCode(rs.getString("lot_code"));
        row.setDescription(rs.getString("description"));

        row.setTotalQuantity(rs.getBigDecimal("total_quantity"));
        row.setTotalUnitCost(rs.getBigDecimal("total_unit_cost"));
        row.setTotalAmount(rs.getBigDecimal("total_amount"));
        row.setInventoryAmount(rs.getBigDecimal("inventory_amount"));
        row.setCostVarianceAmount(rs.getBigDecimal("cost_variance_amount"));
        row.setMovementCount(nullableLong(rs, "movement_count"));

        row.setCanceled(rs.getObject("canceled", Boolean.class));
        row.setCancellationDocument(rs.getObject("cancellation_document", Boolean.class));
        row.setAdjustmentType(rs.getString("adjustment_type"));

        row.setRefType(rs.getString("ref_type"));
        row.setRefCode(rs.getString("ref_code"));
        row.setRefHeaderCode(rs.getString("ref_header_code"));
        row.setRefId(nullableLong(rs, "ref_id"));

        row.setPrdOrdId(nullableLong(rs, "prd_ord_id"));
        row.setPrdOrdCode(rs.getString("prd_ord_code"));

        row.setMissingMasterData(rs.getObject("missing_master_data", Boolean.class));
        return row;
    }
    */

    private ShiftHandoverReportRow mapRow(ResultSet rs) throws SQLException {
        ShiftHandoverReportRow row = new ShiftHandoverReportRow();
        row.setRowKey(rs.getString("row_key"));
        row.setLotTransactionId(nullableLong(rs, "lot_transaction_id"));
        row.setLotHistoryId(nullableLong(rs, "lot_history_id"));
        row.setNo(nullableLong(rs, "no"));
        row.setMovementId(nullableLong(rs, "movement_id"));
        row.setMovementSource(rs.getString("movement_source"));

        row.setHeaderId(nullableLong(rs, "header_id"));
        row.setHeaderCode(rs.getString("header_code"));
        row.setInvTransactionId(nullableLong(rs, "inv_transaction_id"));
        row.setInvTransactionCode(rs.getString("inv_transaction_code"));

        row.setSiteId(nullableLong(rs, "site_id"));
        row.setWarehouseId(nullableLong(rs, "warehouse_id"));
        row.setStatus(rs.getObject("status", Integer.class));
        row.setZoneId(nullableLong(rs, "zone_id"));
        row.setRackId(nullableLong(rs, "rack_id"));
        row.setRowId(nullableLong(rs, "row_id"));
        row.setCellId(row.getRowId());
        row.setCellCode(row.getRowCode());
        row.setCellName(row.getRowName());
        row.setZone(row.getZoneName());
        row.setRack(row.getRackName());
        row.setCell(row.getRowName());

        row.setLocationId(nullableLong(rs, "location_id"));

        row.setCreateBy(rs.getString("create_by"));

        row.setItemId(nullableLong(rs, "item_id"));
        row.setUnit(rs.getString("unit"));

        row.setDocumentNumber(rs.getString("document_number"));
        row.setTransactionCode(rs.getString("transaction_code"));
        row.setTransaction(rs.getString("transaction"));
        row.setTransactionType(rs.getString("transaction_type"));
        row.setDirection(rs.getString("direction"));
        row.setTransDate(rs.getTimestamp("trans_date").toInstant());

        row.setLotId(nullableLong(rs, "lot_id"));
        row.setLotCode(rs.getString("lot_code"));
        row.setDescription(rs.getString("description"));

        row.setTotalQuantity(rs.getBigDecimal("total_quantity"));
        row.setTotalUnitCost(rs.getBigDecimal("total_unit_cost"));
        row.setTotalAmount(rs.getBigDecimal("total_amount"));
        row.setInventoryAmount(rs.getBigDecimal("inventory_amount"));
        row.setCostVarianceAmount(rs.getBigDecimal("cost_variance_amount"));
        row.setMovementCount(nullableLong(rs, "movement_count"));

        row.setCanceled(rs.getObject("canceled", Boolean.class));
        row.setCancellationDocument(rs.getObject("cancellation_document", Boolean.class));
        row.setAdjustmentType(rs.getString("adjustment_type"));

        row.setRefType(rs.getString("ref_type"));
        row.setRefCode(rs.getString("ref_code"));
        row.setRefHeaderCode(rs.getString("ref_header_code"));
        row.setRefId(nullableLong(rs, "ref_id"));

        row.setPrdOrdId(nullableLong(rs, "prd_ord_id"));
        row.setPrdOrdCode(rs.getString("prd_ord_code"));

        row.setMissingMasterData(rs.getObject("missing_master_data", Boolean.class));
        return row;
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static String load(String resource) {
        try {
            var sqlResource = new ClassPathResource(resource);
            String sql = sqlResource.getContentAsString(StandardCharsets.UTF_8);
            // Log nguồn đang được JVM nạp để phân biệt SQL trong build/classes và JAR cũ.
            log.debug("Loaded shift handover SQL: resource={}, url={}, sqlHash={}",
                    resource, sqlResource.getURL(), Integer.toHexString(sql.hashCode()));
            return sql;
        } catch (IOException exception) {
            log.error("Cannot load shift handover SQL resource {}", resource, exception);
            throw reportFailure(ValidationCode.shift_handover_report_sql_unavailable, exception);
        }
    }

    private static void logDatabaseFailure(String operation, DataAccessException exception) {
        Throwable root = exception.getMostSpecificCause();
        if (root instanceof SQLException sqlException) {
            log.error("Shift handover database failure: operation={}, sqlState={}, vendorCode={}, "
                            + "rootCause={}, databaseMessage={}",
                    operation, sqlException.getSQLState(), sqlException.getErrorCode(),
                    root.getClass().getName(), sqlException.getMessage(), exception);
        } else {
            log.error("Shift handover database failure: operation={}, rootCause={}, rootMessage={}",
                    operation, root.getClass().getName(), root.getMessage(), exception);
        }
    }

    private static BusinessException reportFailure(ValidationCode code, Exception cause) {
        // API dùng message key; vẫn giữ nguyên nguyên nhân để chẩn đoán trong log.
        var exception = new BusinessException(code);
        exception.initCause(cause);
        return exception;
    }

    private String keywordPattern(String keyword) {
        return keyword == null || keyword.isBlank()
                ? "%%"
                : "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
    }

}
