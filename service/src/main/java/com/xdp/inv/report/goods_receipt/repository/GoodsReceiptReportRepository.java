package com.xdp.inv.report.goods_receipt.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptAccountEntry;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptAccountingStatus;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportDetail;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportHeader;
import com.xdp.inv.report.goods_receipt.dto.GoodsReceiptReportRequest;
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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

// Bảng kê nhập: GR/ADJ-IN từ transaction; TRANSFER lấy TARGET và tra SOURCE cùng tenant/ref.
// Chọn phiếu có dòng khớp → phân trang phiếu → trả đủ detail và gom hạch toán riêng.
// Ví dụ phiếu nhập P có A: 2 cái/20 tiền và B: 3 cái/45 tiền; lọc hàng A vẫn lấy cả hai dòng P.
// P có tổng lượng=2+3=5 cái, tổng tiền=20+45=65; size=1 nghĩa một phiếu, không phải một detail.
// Nếu B là 3 kg: tổng lượng=null, mixedUnits=true; tổng tiền vẫn 65 (cùng đơn vị tiền).
// LSX/ref lấy transaction nguồn; adjustmentType nhận diện điều chỉnh tăng kiểm kê.
@Repository
@RequiredArgsConstructor
public class GoodsReceiptReportRepository {

    public static final String SQL_RESOURCE = "report/goods_receipt/sql/goods_receipt_report.sql";
    private static final String REPORT_SQL = load();

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    // Bind tenant/bộ lọc vào SQL, chọn và phân trang header trước khi dựng toàn bộ dòng con. JSON
    // detail/accounting đã gom riêng trong SQL để tránh nhân số liệu.
    /** Giai đoạn 2: phiên bản đọc nhãn danh mục Kho.
    public HeaderDataset searchHeaders(
            Long cid, GoodsReceiptReportRequest request, int page, int size) {
        List<ReportRow> rows =
                jdbcTemplate.query(
                        REPORT_SQL.replace("{schema}", dbSchema),
                        parameters(cid, request)
                                .addValue("limit", size)
                                .addValue("offset", (long) page * size),
                        this::mapRow);
        if (rows.isEmpty()) return new HeaderDataset(List.of(), 0);

        Map<Long, GoodsReceiptReportHeader> headers = new LinkedHashMap<>();
        Map<Long, List<GoodsReceiptReportDetail>> details = new LinkedHashMap<>();
        rows.forEach(
                row -> {
                    if (row.header() == null) return;
                    headers.putIfAbsent(row.header().headerId(), row.header());
                    details.computeIfAbsent(row.header().headerId(), ignored -> new ArrayList<>())
                            .add(row.detail());
                });
        List<GoodsReceiptReportHeader> result =
                headers.values().stream()
                        .map(
                                header ->
                                        withDetails(
                                                header,
                                                details.getOrDefault(header.headerId(), List.of())))
                        .toList();
        return new HeaderDataset(result, rows.getFirst().totalElements());
    }
    */

    public HeaderDataset searchHeaders(
            Long cid, GoodsReceiptReportRequest request, int page, int size, String catalog) {
        List<ReportRow> rows =
                jdbcTemplate.query(
                        REPORT_SQL.replace("{schema}", dbSchema),
                        parameters(cid, request)
                                .addValue("catalog", catalog)
                                .addValue("limit", size)
                                .addValue("offset", (long) page * size),
                        this::mapRow);
        if (rows.isEmpty()) return new HeaderDataset(List.of(), 0);

        Map<Long, GoodsReceiptReportHeader> headers = new LinkedHashMap<>();
        Map<Long, List<GoodsReceiptReportDetail>> details = new LinkedHashMap<>();
        rows.forEach(
                row -> {
                    if (row.header() == null) return;
                    headers.putIfAbsent(row.header().headerId(), row.header());
                    details.computeIfAbsent(row.header().headerId(), ignored -> new ArrayList<>())
                            .add(row.detail());
                });
        List<GoodsReceiptReportHeader> result =
                headers.values().stream()
                        .map(
                                header ->
                                        withDetails(
                                                header,
                                                details.getOrDefault(header.headerId(), List.of())))
                        .toList();
        return new HeaderDataset(result, rows.getFirst().totalElements());
    }

    /** Chỉ nạp phạm vi MD trước paging khi request cần lọc tên/mã danh mục. */
    public List<Object[]> findDimensions(Long cid, GoodsReceiptReportRequest request) {
        if (!dbSchema.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("Invalid inventory schema");
        }
        // Tái dùng đúng CTE nguồn của báo cáo để không lệch điều kiện ngày/tenant/TRANSFER.
        int start = REPORT_SQL.lastIndexOf("WITH candidate_headers AS");
        int end = REPORT_SQL.lastIndexOf("matching_headers AS");
        String source = REPORT_SQL.substring(start, end);
        source = source.substring(0, source.lastIndexOf("),") + 1);
        String sql = source + "\n" + """
                SELECT DISTINCT item_id, site_id, warehouse_id, location_id FROM filter_lines
                UNION
                SELECT DISTINCT CAST(NULL AS bigint), CAST(NULL AS bigint), transfer_warehouse_id, CAST(NULL AS bigint)
                FROM filter_lines WHERE transfer_warehouse_id IS NOT NULL
                """;
        return jdbcTemplate.query(sql.replace("{schema}", dbSchema),
                parameters(cid, request).addValue("catalog", "{}"),
                (rs, rowNum) -> new Object[]{nullableLong(rs, "item_id"), nullableLong(rs, "site_id"),
                        nullableLong(rs, "warehouse_id"), nullableLong(rs, "location_id")});
    }

    private MapSqlParameterSource parameters(Long cid, GoodsReceiptReportRequest request) {
        GoodsReceiptReportRequest filter =
                request == null ? new GoodsReceiptReportRequest() : request;
        boolean allKeywords = filter.getKeyword() == null || filter.getKeyword().isBlank();
        String keyword =
                allKeywords
                        ? "%%"
                        : "%" + filter.getKeyword().trim().toLowerCase(Locale.ROOT) + "%";
        return new MapSqlParameterSource()
                .addValue("companyId", cid)
                .addValue("allKeywords", allKeywords)
                .addValue("keyword", keyword)
                .addValue("fromDocumentDate", timestamp(filter.getFromDocumentDate()))
                .addValue("toDocumentDate", timestamp(filter.getToDocumentDate()))
                .addValue("documentNumbers", ReportFilterUtils.text(filter.getDocumentNumbers()))
                .addValue("documentCodes", ReportFilterUtils.text(filter.getDocumentCodes()))
                .addValue("transactions", ReportFilterUtils.upperText(filter.getTransactions()))
                .addValue(
                        "transactionTypeCodes",
                        ReportFilterUtils.upperText(filter.getTransactionTypeCodes()))
                .addValue("siteIds", ReportFilterUtils.ids(filter.getSiteIds()))
                .addValue("itemIds", ReportFilterUtils.ids(filter.getItemIds()))
                .addValue("itemCodes", ReportFilterUtils.text(filter.getItemCodes()))
                .addValue("warehouseIds", ReportFilterUtils.ids(filter.getWarehouseIds()))
                .addValue(
                        "transferWarehouseIds",
                        ReportFilterUtils.ids(filter.getTransferWarehouseIds()))
                .addValue("goodsTypeIds", ReportFilterUtils.ids(filter.getGoodsTypeIds()))
                .addValue("goodsGroupIds", ReportFilterUtils.ids(filter.getGoodsGroupIds()))
                .addValue("units", ReportFilterUtils.text(filter.getUnits()))
                .addValue("lotCodes", ReportFilterUtils.text(filter.getLotCodes()))
                .addValue("materialAccounts", ReportFilterUtils.text(filter.getMaterialAccounts()))
                .addValue(
                        "counterpartAccounts",
                        ReportFilterUtils.text(filter.getCounterpartAccounts()))
                .addValue("canceled", filter.getCanceled());
    }

    // Ánh xạ cột/JSON đã tổng hợp trong SQL sang dữ liệu báo cáo; không tính lại nghiệp vụ hay gom snapshot
    // thêm tại bước mapping.
    /** Giai đoạn 2: phiên bản đọc nhãn danh mục Kho.
    private ReportRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        long totalElements = rs.getLong("total_elements");
        Long headerId = nullableLong(rs, "header_id");
        if (headerId == null) return new ReportRow(null, null, totalElements);
        Timestamp date = rs.getTimestamp("document_date");
        GoodsReceiptReportHeader header =
                new GoodsReceiptReportHeader(
                        headerId,
                        rs.getString("transaction"),
                        rs.getString("document_code"),
                        rs.getString("document_number"),
                        rs.getString("gl_document_number"),
                        date == null ? null : date.toInstant(),
                        rs.getString("header_description"),
                        rs.getObject("cancellation_document", Boolean.class),
                        rs.getString("canceled_document_code"),
                        rs.getObject("canceled", Boolean.class),
                        rs.getLong("detail_count"),
                        rs.getBigDecimal("total_quantity"),
                        rs.getBoolean("mixed_units"),
                        rs.getBigDecimal("total_amount"),
                        List.of(),
                        rs.getString("adjustment_type")
                );
        GoodsReceiptReportDetail detail =
                new GoodsReceiptReportDetail(
                        nullableLong(rs, "movement_id"),
                        nullableLong(rs, "inv_transaction_id"),
                        nullableLong(rs, "item_id"),
                        rs.getString("item_code"),
                        rs.getString("item_name"),
                        nullableLong(rs, "site_id"),
                        rs.getString("site_code"),
                        rs.getString("site_name"),
                        nullableLong(rs, "goods_type_id"),
                        rs.getString("goods_type_code"),
                        rs.getString("goods_type_name"),
                        nullableLong(rs, "goods_group_id"),
                        rs.getString("goods_group_code"),
                        rs.getString("goods_group_name"),
                        nullableLong(rs, "lot_id"),
                        rs.getString("lot_code"),
                        rs.getString("unit"),
                        rs.getBigDecimal("quantity"),
                        rs.getBigDecimal("unit_cost"),
                        rs.getBigDecimal("amount"),
                        nullableLong(rs, "warehouse_id"),
                        rs.getString("warehouse_code"),
                        rs.getString("warehouse_name"),
                        nullableLong(rs, "location_id"),
                        rs.getString("location_code"),
                        rs.getString("location_name"),
                        nullableLong(rs, "transfer_warehouse_id"),
                        rs.getString("transfer_warehouse_code"),
                        rs.getString("transfer_warehouse_name"),
                        rs.getString("detail_description"),
                        accounts(rs.getString("material_accounts")),
                        accounts(rs.getString("counterpart_accounts")),
                        GoodsReceiptAccountingStatus.valueOf(rs.getString("accounting_status")),
                        rs.getBoolean("accounting_balanced"),
                        nullableLong(rs, "prd_ord_id"),
                        rs.getString("prd_ord_code"),
                        rs.getString("line_ref_type"),
                        rs.getString("line_ref_code"),
                        rs.getString("ref_header_code"),
                        nullableLong(rs, "ref_id")
                );
        return new ReportRow(header, detail, totalElements);
    }
    */

    private ReportRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        long totalElements = rs.getLong("total_elements");
        Long headerId = nullableLong(rs, "header_id");
        if (headerId == null) return new ReportRow(null, null, totalElements);
        Timestamp date = rs.getTimestamp("document_date");
        GoodsReceiptReportHeader header =
                new GoodsReceiptReportHeader(
                        headerId,
                        rs.getString("transaction"),
                        rs.getString("document_code"),
                        rs.getString("document_number"),
                        rs.getString("gl_document_number"),
                        date == null ? null : date.toInstant(),
                        rs.getString("header_description"),
                        rs.getObject("cancellation_document", Boolean.class),
                        rs.getString("canceled_document_code"),
                        rs.getObject("canceled", Boolean.class),
                        rs.getLong("detail_count"),
                        rs.getBigDecimal("total_quantity"),
                        rs.getBoolean("mixed_units"),
                        rs.getBigDecimal("total_amount"),
                        List.of(),
                        rs.getString("adjustment_type")
                );
        GoodsReceiptReportDetail detail =
                new GoodsReceiptReportDetail(
                        nullableLong(rs, "movement_id"),
                        nullableLong(rs, "inv_transaction_id"),
                        nullableLong(rs, "item_id"),
                        nullableLong(rs, "site_id"),
                        nullableLong(rs, "lot_id"),
                        rs.getString("lot_code"),
                        rs.getString("unit"),
                        rs.getBigDecimal("quantity"),
                        rs.getBigDecimal("unit_cost"),
                        rs.getBigDecimal("amount"),
                        nullableLong(rs, "warehouse_id"),
                        nullableLong(rs, "location_id"),
                        nullableLong(rs, "transfer_warehouse_id"),
                        rs.getString("detail_description"),
                        accounts(rs.getString("material_accounts")),
                        accounts(rs.getString("counterpart_accounts")),
                        GoodsReceiptAccountingStatus.valueOf(rs.getString("accounting_status")),
                        rs.getBoolean("accounting_balanced"),
                        nullableLong(rs, "prd_ord_id"),
                        rs.getString("prd_ord_code"),
                        rs.getString("line_ref_type"),
                        rs.getString("line_ref_code"),
                        rs.getString("ref_header_code"),
                        nullableLong(rs, "ref_id")
                );
        return new ReportRow(header, detail, totalElements);
    }

    private List<GoodsReceiptAccountEntry> accounts(String json) throws SQLException {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException exception) {
            throw new SQLException("Cannot map goods-receipt accounts", exception);
        }
    }

    // Gắn toàn bộ detail của header đã chọn; không lọc lại detail bằng tiêu chí chọn header vì sẽ làm thiếu
    // dòng phiếu.
    private GoodsReceiptReportHeader withDetails(
            GoodsReceiptReportHeader header, List<GoodsReceiptReportDetail> details) {
        return new GoodsReceiptReportHeader(
                header.headerId(),
                header.transaction(),
                header.documentCode(),
                header.documentNumber(),
                header.glDocumentNumber(),
                header.documentDate(),
                header.description(),
                header.cancellationDocument(),
                header.canceledDocumentCode(),
                header.canceled(),
                header.detailCount(),
                header.totalQuantity(),
                header.mixedUnits(),
                header.totalAmount(),
                List.copyOf(details),
                header.adjustmentType()
        );
    }

    private Timestamp timestamp(java.time.Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private Long nullableLong(ResultSet rs, String name) throws SQLException {
        long value = rs.getLong(name);
        return rs.wasNull() ? null : value;
    }

    private static String load() {
        try {
            return new ClassPathResource(SQL_RESOURCE).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private record ReportRow(
            GoodsReceiptReportHeader header,

            GoodsReceiptReportDetail detail,

            long totalElements
    ) {}

    public record HeaderDataset(
            List<GoodsReceiptReportHeader> rows,

            long totalElements
    ) {}
}
