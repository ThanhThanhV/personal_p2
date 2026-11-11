package com.xdp.inv.report.closing_inventory.repository;

import com.xdp.inv.report.closing_inventory.dto.ClosingInventoryReportRequest;
import com.xdp.inv.report.common.ReportNumbers;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

// Tồn cuối: snapshot on_hand mới nhất tại asOf, không cộng các snapshot lịch sử.
// Lấy đủ kho trong site để định giá site+hàng+unit; phân bổ xong mới lọc kho/phân trang.
// Ví dụ một hàng dùng giá bình quân, cùng site/unit: kho A tồn 2 cái, B tồn 3 cái; tiền site=70.
// WAC site=70/(2+3)=14/cái; phân bổ A=2×14=28, B=3×14=42; tổng tiền kho=70.
// Lọc chỉ kho A vẫn định giá bằng cả A+B trước, nên A vẫn nhận 28, không nhận toàn bộ 70.
// Giá chuẩn theo snapshot lô; dư làm tròn vào kho lượng khác 0 lớn nhất; không chấp nhận lượng âm.
@Repository
@RequiredArgsConstructor
public class ClosingInventoryReportRepository {

    public static final String SQL_RESOURCE =
            "report/closing_inventory/sql/closing_inventory_report.sql";
    private static final String REPORT_SQL = loadSql();

    private final NamedParameterJdbcTemplate jdbcTemplate;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    public LocalDate latestClosedMonth(Long cid) {
        // Chỉ dùng làm mốc mặc định khi request không truyền toDate/asOf/tháng báo cáo.
        String sql =
                "SELECT MAX(month_date) FROM "
                        + dbSchema
                        + ".warehouse_monthly_summary WHERE company_id=:companyId AND closed=TRUE";
        return jdbcTemplate.queryForObject(
                sql, new MapSqlParameterSource("companyId", cid), LocalDate.class);
    }

    // Đọc snapshot gần nhất tại asOf và giá nguồn trong phạm vi tenant; giữ đủ kho của site để service phân
    // bổ giá trước filter kho.
    public List<Object[]> findDimensions(Long cid, Instant toExclusive, ClosingInventoryReportRequest request) {
        return jdbcTemplate.query("""
                SELECT DISTINCT h.item_id, h.site_id, h.warehouse_id
                FROM {schema}.item_warehouse_history h
                WHERE h.company_id = :companyId AND h.status = 1 AND h.trans_date < :toExclusive
                  AND (-1 IN (:siteIds) OR h.site_id IN (:siteIds))
                  AND (-1 IN (:itemIds) OR h.item_id IN (:itemIds))
                """.replace("{schema}", dbSchema), new MapSqlParameterSource("companyId", cid)
                .addValue("toExclusive", Timestamp.from(toExclusive))
                .addValue("siteIds", ids(request.getSiteIds())).addValue("itemIds", ids(request.getItemIds())),
                (rs, index) -> new Object[]{rs.getObject("item_id", Long.class), rs.getObject("site_id", Long.class),
                        rs.getObject("warehouse_id", Long.class), null});
    }

    /** Giai đoạn 2: query cũ lấy nhãn và scope từ danh mục Inventory.
    public List<Row> findClosing(
            Long cid, Instant toExclusive, ClosingInventoryReportRequest request) {
        // toExclusive là cận phải không bao gồm. Ví dụ báo cáo hết ngày 15/07 thì giá trị được truyền vào đây
        // là đúng đầu ngày 16/07 theo múi giờ nghiệp vụ.
        MapSqlParameterSource parameters =
                new MapSqlParameterSource()
                        .addValue("companyId", cid)
                        .addValue("toExclusive", java.sql.Timestamp.from(toExclusive))
                        .addValue("siteIds", ids(request.getSiteIds()))
                        .addValue("siteCodes", texts(request.getSiteCodes()))
                        .addValue("warehouseIds", ids(request.getWarehouseIds()))
                        .addValue("warehouseCodes", texts(request.getWarehouseCodes()))
                        .addValue("warehouseTypes", texts(request.getWarehouseTypes()))
                        .addValue("itemIds", ids(request.getItemIds()))
                        .addValue("itemCodes", texts(request.getItemCodes()))
                        .addValue("itemNames", texts(request.getItemNames()));
        return jdbcTemplate.query(
                REPORT_SQL.replace("{schema}", dbSchema), parameters, this::mapRow);
    }

    */

    public List<Row> findClosing(
            Long cid, Instant toExclusive, ClosingInventoryReportRequest request,
            String catalog, boolean allWarehouses, List<Long> warehouseSiteIds) {
        // toExclusive là cận phải không bao gồm. Ví dụ báo cáo hết ngày 15/07 thì giá trị được truyền vào đây
        // là đúng đầu ngày 16/07 theo múi giờ nghiệp vụ.
        MapSqlParameterSource parameters =
                new MapSqlParameterSource()
                        .addValue("companyId", cid)
                        .addValue("toExclusive", Timestamp.from(toExclusive))
                        .addValue("siteIds", ids(request.getSiteIds()))
                        .addValue("itemIds", ids(request.getItemIds()))
                        .addValue("catalog", catalog)
                        .addValue("allWarehouses", allWarehouses)
                        .addValue("warehouseSiteIds", warehouseSiteIds);
        return jdbcTemplate.query(
                REPORT_SQL.replace("{schema}", dbSchema), parameters, this::mapRow);
    }

    // Sentinel biểu diễn "không lọc", giúp SQL giữ nguyên một cấu trúc cho mọi request.
    private List<Long> ids(List<Long> values) {
        if (values == null) return List.of(-1L);
        List<Long> result = values.stream().filter(Objects::nonNull).distinct().toList();
        return result.isEmpty() ? List.of(-1L) : result;
    }

    /** Giai đoạn 2: mã/tên được lọc sau batch MD, giữ helper cũ để đối chiếu.
    // Mã/tên được chuẩn hóa chữ hoa để so sánh không phân biệt hoa thường.
    private List<String> texts(List<String> values) {
        if (values == null) return List.of("#");
        List<String> result =
                values.stream()
                        .filter(Objects::nonNull)
                        .map(String::trim)
                        .filter(value -> !value.isEmpty())
                        .map(value -> value.toUpperCase(Locale.ROOT))
                        .distinct()
                        .toList();
        return result.isEmpty() ? List.of("#") : result;
    }

    */

    // Ánh xạ cột/JSON đã tổng hợp trong SQL sang dữ liệu báo cáo; không tính lại nghiệp vụ hay gom snapshot
    // thêm tại bước mapping.
    /** Giai đoạn 2: mapper cũ đọc metadata trong ResultSet.
    private Row mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Row(
                nullableLong(rs, "site_id"),
                rs.getString("site_code"),
                rs.getString("site_name"),
                nullableLong(rs, "warehouse_id"),
                rs.getString("warehouse_code"),
                rs.getString("warehouse_name"),
                rs.getString("warehouse_type"),
                nullableLong(rs, "item_id"),
                rs.getString("item_code"),
                rs.getString("item_name"),
                nullableLong(rs, "goods_type_id"),
                rs.getString("goods_type_code"),
                rs.getString("goods_type_name"),
                nullableLong(rs, "goods_group_id"),
                rs.getString("goods_group_code"),
                rs.getString("goods_group_name"),
                rs.getString("pricing_method"),
                rs.getBoolean("stock"),
                rs.getString("unit"),
                ReportNumbers.decimal(rs, "raw_closing_qty"),
                ReportNumbers.decimal(rs, "raw_closing_amount"),
                ReportNumbers.decimal(rs, "site_closing_qty"),
                ReportNumbers.decimal(rs, "site_closing_amount")
        );
    }

    */

    private Row mapRow(ResultSet rs, int rowNum) throws SQLException {
        return new Row(
                nullableLong(rs, "site_id"),
                nullableLong(rs, "warehouse_id"),
                nullableLong(rs, "item_id"),
                rs.getString("unit"),
                ReportNumbers.decimal(rs, "raw_closing_qty"),
                ReportNumbers.decimal(rs, "raw_closing_amount"),
                ReportNumbers.decimal(rs, "site_closing_qty"),
                ReportNumbers.decimal(rs, "site_closing_amount")
        );
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private static String loadSql() {
        try {
            // Fail-fast khi thiếu resource SQL để không khởi động API với query không hoàn chỉnh.
            return new ClassPathResource(SQL_RESOURCE).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    public record Row(
            Long siteId,

            String siteCode,

            String siteName,

            Long warehouseId,

            String warehouseCode,

            String warehouseName,

            String warehouseType,

            Long itemId,

            String itemCode,

            String itemName,

            Long goodsTypeId,

            String goodsTypeCode,

            String goodsTypeName,

            Long goodsGroupId,

            String goodsGroupCode,

            String goodsGroupName,

            String pricingMethod,

            boolean stock,

            String unit,

            BigDecimal rawClosingQty,

            BigDecimal rawClosingAmount,

            BigDecimal siteClosingQty,

            BigDecimal siteClosingAmount
    ) {

        public Row(Long siteId, Long warehouseId, Long itemId, String unit, BigDecimal rawClosingQty,
                BigDecimal rawClosingAmount, BigDecimal siteClosingQty, BigDecimal siteClosingAmount) {
            this(siteId, null, null, warehouseId, null, null, null, itemId, null, null, null, null, null, null,
                    null, null, null, false, unit, rawClosingQty, rawClosingAmount, siteClosingQty, siteClosingAmount);
        }
    }
}
