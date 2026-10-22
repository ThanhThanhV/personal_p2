package com.xdp.inv.report.support.purchase_transaction.repository;

import com.xdp.inv.report.common.ReportFilterUtils;
import com.xdp.inv.report.support.purchase_transaction.dto.PurchaseMovementRequest;
import com.xdp.inv.report.support.purchase_transaction.dto.PurchaseTransactionMovement;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.*;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.List;

/**
 * Đọc movement và truy ngược GR nguồn bằng một SQL trong schema Kho.
 * SQL dài được tách theo feature; các mã nghiệp vụ được bind từ constants chung.
 */
@Repository
@RequiredArgsConstructor
public class PurchaseMovementRepository {

    private static final String SQL = loadSql();

    private final NamedParameterJdbcTemplate jdbc;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema;

    /**
     * Tenant được áp trên mọi bảng; limit gồm dòng sentinel để service phát hiện vượt giới hạn.
     */
    public List<PurchaseTransactionMovement> find(
            Long companyId,
            PurchaseMovementRequest request,
            int limit
    ) {
        if (schema == null || !schema.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new IllegalStateException("Invalid report schema");
        }

        List<String> itemCodes = ReportFilterUtils.text(request.getItemCodes());
        MapSqlParameterSource params = inventoryConstants()
                .addValue("companyId", companyId)
                .addValue("fromDate", Timestamp.from(request.getFromDate()))
                .addValue("toDate", Timestamp.from(request.getToDate()))
                .addValue("transactions", request.getTransactions())
                .addValue("allItems", itemCodes.contains("#"))
                .addValue("itemCodes", new SqlArrayValue("text", itemCodes.toArray()), Types.ARRAY)
                .addValue("itemKeyword", request.getItemKeyword() == null ? "" : request.getItemKeyword().trim())
                .addValue("limit", limit);

        return jdbc.query(SQL.replace("{schema}", schema), params, this::mapMovement);
    }

    /**
     * SQL dùng cùng mã nghiệp vụ với service/handler hiện có, tránh định nghĩa lại GR, ADJ, TRANSFER.
     * TransferType.getValue() là dạng lưu DB (source/target), name() là dạng trả về UI (SOURCE/TARGET).
     */
    private MapSqlParameterSource inventoryConstants() {
        return new MapSqlParameterSource()
                .addValue("receiptType", TransactionType.GR.getValue())
                .addValue("purchaseReceiptType", TransactionType.GR_PO.getValue())
                .addValue("increaseType", TransactionType.ADJ_IN.getValue())
                .addValue("decreaseType", TransactionType.ADJ_OUT.getValue())
                .addValue("transferType", TransactionType.TRANSFER.getValue())
                .addValue("legacyTransferType", TransactionType.TRN.getValue())
                .addValue("cancelReferenceType", RefType.DOCUMENT_CANCEL.getValue())
                .addValue("sourceDirection", TransferType.SOURCE.getValue())
                .addValue("targetDirection", TransferType.TARGET.getValue())
                .addValue("increaseCommand", Command.INCREASE.name())
                .addValue("decreaseCommand", Command.DECREASE.name())
                .addValue("splitAction", LotAction.SPLIT.name())
                .addValue("mergeAction", LotAction.MERGE.name())
                .addValue("transferAction", LotAction.TRANSFER.name())
                .addValue("activeSerialState", SerialState.ACTIVE.getValue());
    }

    /**
     * Giữ snapshot tiền thô; không phân bổ lại theo số lô hoặc số serial tại Kho.
     */
    private PurchaseTransactionMovement mapMovement(ResultSet rs, int rowNumber) throws SQLException {
        return new PurchaseTransactionMovement(
                rs.getLong("transaction_id"),
                rs.getLong("movement_id"),
                rs.getTimestamp("document_date").toInstant(),
                rs.getString("document_code"),
                rs.getString("reference_document"),
                rs.getString("transaction"),
                rs.getBoolean("reversal"),
                rs.getString("source_gr_code"),
                rs.getObject("source_gr_transaction_id", Long.class),
                rs.getInt("source_count"),
                rs.getString("item_code"),
                rs.getString("item_name"),
                rs.getString("lot_code"),
                rs.getString("serial_numbers"),
                rs.getString("unit"),
                rs.getBigDecimal("quantity"),
                rs.getBigDecimal("unit_cost"),
                rs.getBigDecimal("transaction_amount"),
                rs.getString("currency"),
                rs.getString("gl_document_code"),
                rs.getString("movement_direction"),
                rs.getString("warehouse_code"),
                rs.getString("warehouse_name"),
                rs.getString("related_warehouse_code"),
                rs.getString("related_warehouse_name")
        );
    }

    private static String loadSql() {
        try {
            return new ClassPathResource("report/support/purchase_transaction/sql/purchase_movements.sql")
                    .getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
