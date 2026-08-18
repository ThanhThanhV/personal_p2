package com.xdp.inv.report.item_history.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRequest;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportRow;
import com.xdp.inv.report.item_history.dto.ItemHistoryReportSort;
import com.xdp.inv.report.item_history.dto.ItemUnitExchange;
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
import java.util.List;
import java.util.Locale;
import java.util.Objects;

@Repository
@RequiredArgsConstructor
public class ItemHistoryReportCustomRepository {
    public static final String SQL_RESOURCE = "report/item_history/sql/item_history_report.sql";
    private static final List<Long> ALL_IDS = List.of(-1L);
    private static final List<String> ALL_TEXT = List.of("#");
    private static final String REPORT_SQL = loadSql();

    private final NamedParameterJdbcTemplate jdbcTemplate;
    private final ObjectMapper objectMapper;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String dbSchema;

    /** One invocation and one SQL statement provide rows plus the windowed total count. */
    public Dataset search(Long companyId, ItemHistoryReportRequest request, int page, int size,
                          ItemHistoryReportSort sort, String direction) {
        List<DataRow> rows = jdbcTemplate.query(REPORT_SQL.replace("{schema}", dbSchema),
                parameters(companyId, request, page, size, sort, direction), this::mapRow);
        long total = rows.isEmpty() ? 0 : rows.getFirst().totalElements();
        return new Dataset(rows.stream().map(DataRow::row).toList(), total);
    }

    private MapSqlParameterSource parameters(Long companyId, ItemHistoryReportRequest request, int page, int size,
                                              ItemHistoryReportSort sort, String direction) {
        ItemHistoryReportRequest filter = request == null ? new ItemHistoryReportRequest() : request;
        String keyword = filter.getKeyword() == null || filter.getKeyword().isBlank()
                ? "%%" : "%" + filter.getKeyword().trim().toLowerCase(Locale.ROOT) + "%";
        return new MapSqlParameterSource()
                .addValue("companyId", companyId).addValue("keyword", keyword)
                .addValue("fromDate", filter.getFromDate()).addValue("toDate", filter.getToDate())
                .addValue("itemIds", ids(filter.getItemIds())).addValue("siteIds", ids(filter.getSiteIds()))
                .addValue("warehouseIds", ids(filter.getWarehouseIds()))
                .addValue("transactionTypes", text(filter.getTransactionTypes()))
                .addValue("transactionCodes", text(filter.getTransactionCodes()))
                .addValue("batchNumbers", text(filter.getBatchNumbers()))
                .addValue("canceled", filter.getCanceled()).addValue("sort", sort.name())
                .addValue("direction", direction).addValue("limit", size).addValue("offset", (long) page * size);
    }

    private DataRow mapRow(ResultSet rs, int rowNum) throws SQLException {
        java.sql.Timestamp date = rs.getTimestamp("transaction_date");
        ItemHistoryReportRow row = new ItemHistoryReportRow(
                nullableLong(rs, "item_id"), rs.getString("item_code"), rs.getString("item_name"),
                nullableLong(rs, "site_id"), rs.getString("site_code"), rs.getString("site_name"),
                nullableLong(rs, "warehouse_id"), rs.getString("warehouse_code"), rs.getString("warehouse_name"),
                rs.getString("transaction_type"), nullableLong(rs, "lot_id"), rs.getString("batch_number"),
                rs.getString("transaction_code"), rs.getString("document_number"),
                date == null ? null : date.toLocalDateTime(), rs.getBigDecimal("quantity"),
                rs.getBigDecimal("unit_cost"), rs.getBigDecimal("amount"), rs.getObject("canceled", Boolean.class),
                rs.getString("ref_code"), rs.getString("ref_type"), rs.getString("base_unit"),
                rs.getString("exchange_unit"), exchanges(rs.getString("unit_exchanges")));
        return new DataRow(row, rs.getLong("total_elements"));
    }

    private List<ItemUnitExchange> exchanges(String json) throws SQLException {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (JsonProcessingException exception) {
            throw new SQLException("Cannot map item unit exchanges", exception);
        }
    }

    private Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }

    private List<Long> ids(List<Long> values) {
        if (values == null) return ALL_IDS;
        List<Long> result = values.stream().filter(Objects::nonNull).distinct().toList();
        return result.isEmpty() ? ALL_IDS : result;
    }

    private List<String> text(List<String> values) {
        if (values == null) return ALL_TEXT;
        List<String> result = values.stream().filter(Objects::nonNull).map(String::trim)
                .filter(value -> !value.isEmpty()).distinct().toList();
        return result.isEmpty() ? ALL_TEXT : result;
    }

    private static String loadSql() {
        try {
            return new ClassPathResource(SQL_RESOURCE).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }

    private record DataRow(ItemHistoryReportRow row, long totalElements) {}
    public record Dataset(List<ItemHistoryReportRow> rows, long totalElements) {}
}
