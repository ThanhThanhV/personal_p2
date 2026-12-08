package com.xdp.inv.report.goods_issue.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueAccountEntry;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueAccountingStatus;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueLotDetail;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportHeader;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportRequest;
import com.xdp.inv.report.goods_issue.dto.GoodsIssueReportTransaction;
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

// Bảng kê xuất: GI/ADJ-OUT/TRANSFER SOURCE; GI-RET chỉ khi includeReturns=true.
// Phân trang phiếu trước, lấy đủ transaction/lô; gom tiền lô và hạch toán riêng.
// Ví dụ lô xuất quantity=3, unit_cost=120, unit_cost_at_time=100; ba giá trị tiền khác nhau:
// amount=3×120=360; inventoryAmount=3×100=300; costVarianceAmount=360-300=60.
// DOCUMENT-CANCEL trả lượng -3, tiền -360/-300, chênh lệch -60; không cộng thêm 60 vào tiền 360.
// LSX/ref từ transaction; adjustmentType nhận diện điều chỉnh giảm; đối soát sai số 0,000001.
@Repository
@RequiredArgsConstructor
public class GoodsIssueReportRepository {

    public static final String SQL_RESOURCE = "report/goods_issue/sql/goods_issue_report.sql";
    private static final String REPORT_SQL = load();

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    // Bind tenant/bộ lọc vào SQL, chọn và phân trang header trước khi dựng toàn bộ dòng con. JSON
    // detail/accounting đã gom riêng trong SQL để tránh nhân số liệu.
    /** Giai đoạn 2: phiên bản đọc nhãn danh mục Kho.
    public HeaderDataset searchHeaders(
            Long companyId, GoodsIssueReportRequest request, int page, int size) {
        List<ReportRow> rows =
                jdbcTemplate.query(
                        REPORT_SQL.replace("{schema}", dbSchema),
                        parameters(companyId, request)
                                .addValue("limit", size)
                                .addValue("offset", (long) page * size),
                        this::mapRow);
        if (rows.isEmpty()) return new HeaderDataset(List.of(), 0);

        Map<Long, GoodsIssueReportHeader> headers = new LinkedHashMap<>();
        Map<Long, List<GoodsIssueReportTransaction>> transactions = new LinkedHashMap<>();
        for (ReportRow row : rows) {
            if (row.header() == null) continue;
            headers.putIfAbsent(row.header().headerId(), row.header());
            transactions
                    .computeIfAbsent(row.header().headerId(), ignored -> new ArrayList<>())
                    .add(row.transaction());
        }
        List<GoodsIssueReportHeader> result =
                headers.values().stream()
                        .map(
                                header ->
                                        withTransactions(
                                                header,
                                                transactions.getOrDefault(
                                                        header.headerId(), List.of())))
                        .toList();
        return new HeaderDataset(result, rows.getFirst().totalElements());
    }
    */

    public HeaderDataset searchHeaders(
            Long companyId, GoodsIssueReportRequest request, int page, int size, String catalog) {
        List<ReportRow> rows =
                jdbcTemplate.query(
                        REPORT_SQL.replace("{schema}", dbSchema),
                        parameters(companyId, request)
                                .addValue("catalog", catalog)
                                .addValue("limit", size)
                                .addValue("offset", (long) page * size),
                        this::mapRow);
        if (rows.isEmpty()) return new HeaderDataset(List.of(), 0);

        Map<Long, GoodsIssueReportHeader> headers = new LinkedHashMap<>();
        Map<Long, List<GoodsIssueReportTransaction>> transactions = new LinkedHashMap<>();
        for (ReportRow row : rows) {
            if (row.header() == null) continue;
            headers.putIfAbsent(row.header().headerId(), row.header());
            transactions
                    .computeIfAbsent(row.header().headerId(), ignored -> new ArrayList<>())
                    .add(row.transaction());
        }
        List<GoodsIssueReportHeader> result =
                headers.values().stream()
                        .map(
                                header ->
                                        withTransactions(
                                                header,
                                                transactions.getOrDefault(
                                                        header.headerId(), List.of())))
                        .toList();
        return new HeaderDataset(result, rows.getFirst().totalElements());
    }

    /** Chỉ nạp phạm vi MD trước paging khi request cần lọc tên/mã danh mục. */
    public List<Object[]> findDimensions(Long cid, GoodsIssueReportRequest request) {
        if (!dbSchema.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalArgumentException("Invalid inventory schema");
        }
        // Tái dùng đúng CTE nguồn của báo cáo để không lệch điều kiện ngày/tenant/TRANSFER.
        int start = REPORT_SQL.lastIndexOf("WITH candidate_headers AS");
        int end = REPORT_SQL.lastIndexOf("matching_headers AS");
        String source = REPORT_SQL.substring(start, end);
        source = source.substring(0, source.lastIndexOf("),") + 1);
        String sql = source + "\n" + """
                SELECT DISTINCT it.item_id, it.site_id, it.warehouse_id, it.location_id
                FROM candidate_headers ih
                JOIN {schema}.inv_transaction it
                    ON it.company_id = :companyId AND it.inv_header_id = ih.id AND it.status = 1
                UNION
                SELECT DISTINCT CAST(NULL AS bigint), lt.site_id, lt.warehouse_id, lt.location_id
                FROM candidate_headers ih
                JOIN {schema}.inv_transaction it
                    ON it.company_id = :companyId AND it.inv_header_id = ih.id AND it.status = 1
                JOIN {schema}.lot_transaction lt
                    ON lt.company_id = :companyId AND lt.inv_transaction_id = it.id AND lt.status IN (1, 5)
                    AND (ih.transaction <> 'TRANSFER' OR UPPER(lt.ref_type) = 'SOURCE')
                """;
        return jdbcTemplate.query(sql.replace("{schema}", dbSchema),
                parameters(cid, request).addValue("catalog", "{}"),
                (rs, rowNum) -> new Object[]{nullableLong(rs, "item_id"), nullableLong(rs, "site_id"),
                        nullableLong(rs, "warehouse_id"), nullableLong(rs, "location_id")});
    }

    private MapSqlParameterSource parameters(Long companyId, GoodsIssueReportRequest request) {
        GoodsIssueReportRequest filter = request == null ? new GoodsIssueReportRequest() : request;
        boolean allKeywords = filter.getKeyword() == null || filter.getKeyword().isBlank();
        String keyword =
                allKeywords
                        ? "%%"
                        : "%" + filter.getKeyword().trim().toLowerCase(Locale.ROOT) + "%";
        return new MapSqlParameterSource()
                .addValue("companyId", companyId)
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
                .addValue(
                        "transactionTypes",
                        ReportFilterUtils.upperText(filter.getTransactionTypes()))
                .addValue("includeReturns", Boolean.TRUE.equals(filter.getIncludeReturns()))
                .addValue("siteIds", ReportFilterUtils.ids(filter.getSiteIds()))
                .addValue("itemIds", ReportFilterUtils.ids(filter.getItemIds()))
                .addValue("itemCodes", ReportFilterUtils.text(filter.getItemCodes()))
                .addValue("warehouseIds", ReportFilterUtils.ids(filter.getWarehouseIds()))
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
        Timestamp documentDate = rs.getTimestamp("document_date");
        GoodsIssueReportHeader header =
                new GoodsIssueReportHeader(
                        headerId,
                        rs.getString("transaction"),
                        rs.getString("trans_type"),
                        rs.getString("document_code"),
                        rs.getString("document_no"),
                        rs.getString("invoice_no"),
                        documentDate == null ? null : documentDate.toInstant(),
                        rs.getString("header_description"),
                        "DOCUMENT-CANCEL".equals(rs.getString("ref_type")),
                        "DOCUMENT-CANCEL".equals(rs.getString("ref_type"))
                            ? rs.getString("ref_code")
                            : null,
                        rs.getObject("canceled", Boolean.class),
                        rs.getLong("transaction_count"),
                        rs.getBigDecimal("total_quantity"),
                        rs.getBoolean("mixed_units"),
                        rs.getBigDecimal("total_amount"),
                        List.of(),
                        rs.getString("adjustment_type")
                );

        GoodsIssueReportTransaction transaction =
                new GoodsIssueReportTransaction(
                        nullableLong(rs, "inv_transaction_id"),
                        rs.getString("transaction_code"),
                        rs.getString("pricing_method"),
                        nullableLong(rs, "item_id"),
                        rs.getString("item_code"),
                        rs.getString("item_name"),
                        nullableLong(rs, "goods_type_id"),
                        rs.getString("goods_type_code"),
                        rs.getString("goods_type_name"),
                        nullableLong(rs, "goods_group_id"),
                        rs.getString("goods_group_code"),
                        rs.getString("goods_group_name"),
                        nullableLong(rs, "site_id"),
                        rs.getString("site_code"),
                        rs.getString("site_name"),
                        nullableLong(rs, "warehouse_id"),
                        rs.getString("warehouse_code"),
                        rs.getString("warehouse_name"),
                        nullableLong(rs, "location_id"),
                        rs.getString("location_code"),
                        rs.getString("location_name"),
                        rs.getString("unit"),
                        rs.getBigDecimal("requested_quantity"),
                        rs.getBigDecimal("quantity"),
                        rs.getBigDecimal("unit_cost"),
                        rs.getBoolean("mixed_lot_costs"),
                        rs.getBigDecimal("stored_amount"),
                        rs.getBigDecimal("amount"),
                        rs.getBigDecimal("inventory_amount"),
                        rs.getBigDecimal("cost_variance_amount"),
                        rs.getBoolean("quantity_matched"),
                        rs.getBoolean("amount_matched"),
                        rs.getString("transaction_description"),
                        json(
                            rs.getString("debit_accounts"),
                            new TypeReference<List<GoodsIssueAccountEntry>>() {}),
                        json(
                            rs.getString("credit_accounts"),
                            new TypeReference<List<GoodsIssueAccountEntry>>() {}),
                        rs.getBigDecimal("debit_total"),
                        rs.getBigDecimal("credit_total"),
                        GoodsIssueAccountingStatus.valueOf(rs.getString("accounting_status")),
                        rs.getBoolean("accounting_balanced"),
                        json(
                            rs.getString("lots"),
                            new TypeReference<List<GoodsIssueLotDetail>>() {}),
                        nullableLong(rs, "prd_ord_id"),
                        rs.getString("prd_ord_code"),
                        rs.getString("line_ref_type"),
                        rs.getString("line_ref_code"),
                        rs.getString("ref_header_code"),
                        nullableLong(rs, "ref_id")
                );
        return new ReportRow(header, transaction, totalElements);
    }
    */

    private ReportRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        long totalElements = rs.getLong("total_elements");
        Long headerId = nullableLong(rs, "header_id");
        if (headerId == null) return new ReportRow(null, null, totalElements);
        Timestamp documentDate = rs.getTimestamp("document_date");
        GoodsIssueReportHeader header =
                new GoodsIssueReportHeader(
                        headerId,
                        rs.getString("transaction"),
                        rs.getString("trans_type"),
                        rs.getString("document_code"),
                        rs.getString("document_no"),
                        rs.getString("invoice_no"),
                        documentDate == null ? null : documentDate.toInstant(),
                        rs.getString("header_description"),
                        "DOCUMENT-CANCEL".equals(rs.getString("ref_type")),
                        "DOCUMENT-CANCEL".equals(rs.getString("ref_type"))
                            ? rs.getString("ref_code")
                            : null,
                        rs.getObject("canceled", Boolean.class),
                        rs.getLong("transaction_count"),
                        rs.getBigDecimal("total_quantity"),
                        rs.getBoolean("mixed_units"),
                        rs.getBigDecimal("total_amount"),
                        List.of(),
                        rs.getString("adjustment_type")
                );

        GoodsIssueReportTransaction transaction =
                new GoodsIssueReportTransaction(
                        nullableLong(rs, "inv_transaction_id"),
                        rs.getString("transaction_code"),
                        rs.getString("pricing_method"),
                        nullableLong(rs, "item_id"),
                        nullableLong(rs, "site_id"),
                        nullableLong(rs, "warehouse_id"),
                        nullableLong(rs, "location_id"),
                        rs.getString("unit"),
                        rs.getBigDecimal("requested_quantity"),
                        rs.getBigDecimal("quantity"),
                        rs.getBigDecimal("unit_cost"),
                        rs.getBoolean("mixed_lot_costs"),
                        rs.getBigDecimal("stored_amount"),
                        rs.getBigDecimal("amount"),
                        rs.getBigDecimal("inventory_amount"),
                        rs.getBigDecimal("cost_variance_amount"),
                        rs.getBoolean("quantity_matched"),
                        rs.getBoolean("amount_matched"),
                        rs.getString("transaction_description"),
                        json(
                            rs.getString("debit_accounts"),
                            new TypeReference<List<GoodsIssueAccountEntry>>() {}),
                        json(
                            rs.getString("credit_accounts"),
                            new TypeReference<List<GoodsIssueAccountEntry>>() {}),
                        rs.getBigDecimal("debit_total"),
                        rs.getBigDecimal("credit_total"),
                        GoodsIssueAccountingStatus.valueOf(rs.getString("accounting_status")),
                        rs.getBoolean("accounting_balanced"),
                        json(
                            rs.getString("lots"),
                            new TypeReference<List<GoodsIssueLotDetail>>() {}),
                        nullableLong(rs, "prd_ord_id"),
                        rs.getString("prd_ord_code"),
                        rs.getString("line_ref_type"),
                        rs.getString("line_ref_code"),
                        rs.getString("ref_header_code"),
                        nullableLong(rs, "ref_id")
                );
        return new ReportRow(header, transaction, totalElements);
    }

    private <T> T json(String value, TypeReference<T> type) throws SQLException {
        try {
            return objectMapper.readValue(value == null || value.isBlank() ? "[]" : value, type);
        } catch (JsonProcessingException exception) {
            throw new SQLException("Cannot map goods-issue nested data", exception);
        }
    }

    // Gắn toàn bộ transaction/lô của header đã chọn; không cắt trang hay lọc lại từng dòng con.
    private GoodsIssueReportHeader withTransactions(
            GoodsIssueReportHeader header, List<GoodsIssueReportTransaction> transactions) {
        return new GoodsIssueReportHeader(
                header.headerId(),
                header.transaction(),
                header.transactionType(),
                header.documentCode(),
                header.documentNumber(),
                header.glDocumentNumber(),
                header.documentDate(),
                header.description(),
                header.cancellationDocument(),
                header.canceledDocumentCode(),
                header.canceled(),
                header.transactionCount(),
                header.totalQuantity(),
                header.mixedUnits(),
                header.totalAmount(),
                List.copyOf(transactions),
                header.adjustmentType()
        );
    }

    private Timestamp timestamp(java.time.Instant value) {
        return value == null ? null : Timestamp.from(value);
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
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
            GoodsIssueReportHeader header,

            GoodsIssueReportTransaction transaction,

            long totalElements
    ) {}

    public record HeaderDataset(
            List<GoodsIssueReportHeader> rows,

            long totalElements
    ) {}
}
