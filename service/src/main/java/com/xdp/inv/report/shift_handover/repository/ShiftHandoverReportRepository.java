package com.xdp.inv.report.shift_handover.repository;

import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.inv.report.shift_handover.dto.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Set;

// Một SQL tạo nguồn → chi tiết → lọc → tổng → trang; không gọi repo/report legacy.
// Ví dụ 23 dòng, page=3/size=10: content rỗng nhưng metadata vẫn totalElements=23.
@Repository
@RequiredArgsConstructor
public class ShiftHandoverReportRepository {
    public static final String SQL_RESOURCE = "report/shift_handover/sql/shift_handover_report.sql";
    private static final String REPORT_SQL = load(SQL_RESOURCE);
    private static final String LOCATION_SQL = load("report/shift_handover/sql/shift_handover_locations.sql");
    private final NamedParameterJdbcTemplate jdbc;
    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema;

    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public Dataset search(Long companyId, ShiftHandoverReportRequest request, int page, int size,
            ShiftHandoverReportSort sort, String direction) {
        var result = jdbc.query(REPORT_SQL.replace("{schema}", schema),
                parameters(companyId, request, page, size, sort, direction), this::map);
        if (result.isEmpty()) throw new IllegalStateException("Shift report totals row is missing");
        Metadata metadata = result.getFirst();
        return new Dataset(result.stream().map(Metadata::row).filter(java.util.Objects::nonNull).toList(),
                metadata.totalElements(), metadata.totals());
    }

    // Tên/cấu trúc vị trí đọc một lần cho các kho của trang; không load toàn kho của công ty.
    @org.springframework.transaction.annotation.Transactional(readOnly = true)
    public List<LocationNode> locations(Long companyId, Set<Long> warehouseIds) {
        if (warehouseIds.isEmpty()) return List.of();
        return jdbc.query(LOCATION_SQL.replace("{schema}", schema), new MapSqlParameterSource()
                .addValue("companyId", companyId).addValue("warehouseIds", warehouseIds),
                (rs, index) -> new LocationNode(rs.getLong("id"), rs.getLong("warehouse_id"),
                        nullableLong(rs, "parent_id"), rs.getString("name"), rs.getString("type")));
    }

    private MapSqlParameterSource parameters(Long companyId, ShiftHandoverReportRequest r,
            int page, int size, ShiftHandoverReportSort sort, String direction) {
        var params = new MapSqlParameterSource().addValue("companyId", companyId)
                .addValue("fromDate", Timestamp.from(r.getFromDate()))
                .addValue("toDate", Timestamp.from(r.getToDate()))
                .addValue("canceled", r.getCanceled())
                .addValue("keyword", r.getKeyword() == null || r.getKeyword().isBlank() ? "%%"
                        : "%" + r.getKeyword().trim().toLowerCase(java.util.Locale.ROOT) + "%")
                .addValue("sort", sort.name()).addValue("direction", direction)
                .addValue("limit", size).addValue("offset", (long) page * size);
        params.addValue("siteIds", ReportFilterUtils.ids(r.getSiteIds()));
        params.addValue("warehouseIds", ReportFilterUtils.ids(r.getWarehouseIds()));
        params.addValue("locationIds", ReportFilterUtils.ids(r.getLocationIds()));
        params.addValue("itemIds", ReportFilterUtils.ids(r.getItemIds()));
        params.addValue("siteCodes", ReportFilterUtils.upperText(r.getSiteCodes()));
        params.addValue("warehouseCodes", ReportFilterUtils.upperText(r.getWarehouseCodes()));
        params.addValue("locationCodes", ReportFilterUtils.upperText(r.getLocationCodes()));
        params.addValue("itemCodes", ReportFilterUtils.upperText(r.getItemCodes()));
        params.addValue("lotCodes", ReportFilterUtils.upperText(r.getLotCodes()));
        params.addValue("transactions", ReportFilterUtils.upperText(r.getTransactions()));
        params.addValue("adjustmentTypes", ReportFilterUtils.upperText(r.getAdjustmentTypes()));
        params.addValue("transactionCodes", ReportFilterUtils.upperText(r.getTransactionCodes()));
        params.addValue("prdOrdCodes", ReportFilterUtils.upperText(r.getPrdOrdCodes()));
        params.addValue("refHeaderCodes", ReportFilterUtils.upperText(r.getRefHeaderCodes()));
        params.addValue("units", ReportFilterUtils.upperText(r.getUnits()));
        params.addValue("creatorIds", ReportFilterUtils.text(r.getCreatorIds()));
        return params;
    }

    // Map nullable metadata riêng: LEFT JOIN page rỗng không được sinh một dòng giả ID=0.
    private Metadata map(ResultSet rs, int index) throws SQLException {
        ShiftHandoverReportTotal totals = new ShiftHandoverReportTotal(
                rs.getBigDecimal("report_quantity"), rs.getBigDecimal("report_increase_quantity"),
                rs.getBigDecimal("report_decrease_quantity"), rs.getBigDecimal("report_amount"),
                rs.getBigDecimal("report_inventory_amount"), rs.getBigDecimal("report_cost_variance_amount"),
                rs.getString("report_unit"), rs.getBoolean("report_mixed_units"));
        long totalElements = rs.getLong("report_total_elements");
        if (nullableLong(rs, "movement_id") == null) return new Metadata(null, totalElements, totals);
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
        row.setSiteId(nullableLong(rs, "site_id"));
        row.setSiteCode(rs.getString("site_code"));
        row.setSiteName(rs.getString("site_name"));
        row.setWarehouseId(nullableLong(rs, "warehouse_id"));
        row.setWarehouseCode(rs.getString("warehouse_code"));
        row.setWarehouse(rs.getString("warehouse"));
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
        return new Metadata(row, totalElements, totals);
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static String load(String resource) {
        try { return new ClassPathResource(resource).getContentAsString(StandardCharsets.UTF_8); }
        catch (IOException exception) { throw new ExceptionInInitializerError(exception); }
    }

    private record Metadata(ShiftHandoverReportRow row, long totalElements, ShiftHandoverReportTotal totals) {}
    public record Dataset(List<ShiftHandoverReportRow> rows, long totalElements, ShiftHandoverReportTotal totals) {}
    public record LocationNode(Long id, Long warehouseId, Long parentId, String name, String type) {}
}
