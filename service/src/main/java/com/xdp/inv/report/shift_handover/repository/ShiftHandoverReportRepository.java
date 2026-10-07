package com.xdp.inv.report.shift_handover.repository;

import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportRequest;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverLocationOption;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverLocationLevel;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverLocationOptionsRequest;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportRow;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportSort;
import com.xdp.inv.report.shift_handover.dto.ShiftHandoverReportTotal;
import com.xdp.inv.report.shift_handover.record.ShiftHandoverReportMetadata;
import com.xdp.inv.report.shift_handover.record.ShiftHandoverReportDataset;
import com.xdp.inv.report.shift_handover.record.ShiftHandoverReportLocationNode;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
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
import java.util.Set;

// Một SQL tạo nguồn → chi tiết → lọc → tổng → trang trong cùng lần đọc dữ liệu.
// Ví dụ 23 dòng, page=3/size=10: content rỗng nhưng metadata vẫn totalElements=23.
@Repository
@RequiredArgsConstructor
@Slf4j
public class ShiftHandoverReportRepository {

    public static final String SQL_RESOURCE = "report/shift_handover/sql/shift_handover_report.sql";
    private static final String REPORT_SQL = load(SQL_RESOURCE);
    private static final String LOCATION_SQL = load("report/shift_handover/sql/shift_handover_locations.sql");
    private static final String OPTIONS_SQL = load("report/shift_handover/sql/shift_handover_location_options.sql");
    private final NamedParameterJdbcTemplate jdbc;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema;

    @Transactional(readOnly = true)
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
            log.error("Cannot query shift handover report for company {}", companyId, exception);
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
            log.error("Cannot query shift handover locations for company {}", companyId, exception);
            throw reportFailure(ValidationCode.shift_handover_report_query_failed, exception);
        }
    }

    // Danh mục có phân trang; bộ lọc nhiều cấp áp dụng trước count và LIMIT.
    @Transactional(readOnly = true)
    public Page<ShiftHandoverLocationOption> locationOptions(
            Long companyId, ShiftHandoverLocationLevel level,
            ShiftHandoverLocationOptionsRequest request, int page, int size
    ) {
        var params = new MapSqlParameterSource()
                .addValue("companyId", companyId)
                .addValue("level", level == ShiftHandoverLocationLevel.CELL ? "ROW" : level.name())
                .addValue("status", request.getStatus())
                .addValue("keyword", keywordPattern(request.getKeyword()))
                .addValue("limit", size)
                .addValue("offset", (long) page * size);
        params.addValue("siteIds", ReportFilterUtils.ids(request.getSiteIds()));
        params.addValue("siteCodes", ReportFilterUtils.upperText(request.getSiteCodes()));
        params.addValue("warehouseIds", ReportFilterUtils.ids(request.getWarehouseIds()));
        params.addValue("warehouseCodes", ReportFilterUtils.upperText(request.getWarehouseCodes()));
        params.addValue("zoneIds", ReportFilterUtils.ids(request.getZoneIds()));
        params.addValue("zoneCodes", ReportFilterUtils.upperText(request.getZoneCodes()));
        params.addValue("rackIds", ReportFilterUtils.ids(request.getRackIds()));
        params.addValue("rackCodes", ReportFilterUtils.upperText(request.getRackCodes()));
        try {
            var rows = jdbc.queryForList(OPTIONS_SQL.replace("{schema}", schema), params);
            if (rows.isEmpty()) {
                throw new BusinessException(ValidationCode.shift_handover_report_totals_missing);
            }
            long count = ((Number) rows.getFirst().get("total_elements")).longValue();
            var content = rows.stream().filter(row -> row.get("id") != null)
                    .map(row -> new ShiftHandoverLocationOption(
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
            log.error("Cannot query shift handover location options for company {}", companyId, exception);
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

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static String load(String resource) {
        try {
            return new ClassPathResource(resource).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            log.error("Cannot load shift handover SQL resource {}", resource, exception);
            throw reportFailure(ValidationCode.shift_handover_report_sql_unavailable, exception);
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
