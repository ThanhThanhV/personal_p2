package com.xdp.inv.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.dto.ProductionCostData.Accounting;
import com.xdp.inv.dto.ProductionCostData.AccountingChange;
import com.xdp.inv.dto.ProductionCostData.Change;
import com.xdp.inv.dto.ProductionCostData.Header;
import com.xdp.inv.dto.ProductionCostData.HeaderMatch;
import com.xdp.inv.dto.ProductionCostData.Line;
import com.xdp.inv.dto.ProductionCostData.Selector;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.header.InvHeaderWriter.Patch;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.request.ProductionCostUpdateRequest;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.ProductionCostValidation;
import lombok.RequiredArgsConstructor;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * I/O theo tập dữ liệu cho bổ sung giá sản xuất. Không dùng entity managed để tránh auto-flush trước snapshot.
 * Mọi SQL dùng cùng connection transaction Spring; header luôn chốt cuối qua writer chung và version guard.
 */
@Repository
@RequiredArgsConstructor
@RegisterReflectionForBinding({Selector.class, Change.class,
        AccountingChange.class})
public class ProductionCostRepository {

    public static final int MAX_HEADERS = 500;
    public static final int MAX_LOADED_LINES = 10000;
    public static final int MAX_ACCOUNTING_ROWS = MAX_LOADED_LINES * 2;

    private final NamedParameterJdbcTemplate jdbc;
    private final ObjectMapper objectMapper;
    private final DataSource dataSource;
    private final InvHeaderWriter headerWriter;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema;

    public List<HeaderMatch> resolveHeaders(
            RequestContext context, List<ProductionCostUpdateRequest> requests) {
        List<Selector> selectors = IntStream.range(0, requests.size())
                .mapToObj(index -> new Selector(
                        index,
                        text(requests.get(index).getInvHeaderCode()),
                        requests.get(index).getProductionOrderId(),
                        text(requests.get(index).getProductionOrderCode())
                ))
                .toList();

        // Cùng một dòng phải thỏa cả ID/code LSX. COALESCE chỉ dùng header legacy khi dòng thiếu liên kết.
        // Mã phiếu chỉ định rõ được đọc cả khi sai trạng thái để báo nguyên nhân thật; service vẫn chặn trước ghi.
        // Chọn theo LSX giữ phạm vi GR-PROD đã duyệt, tránh kéo cả GI/nháp không thuộc lệnh bổ sung giá.
        return jdbc.query(sql("""
                SELECT s."requestIndex", h.id
                FROM jsonb_to_recordset(CAST(:selectors AS jsonb)) AS s(
                    "requestIndex" integer, "invHeaderCode" text,
                    "productionOrderId" bigint, "productionOrderCode" text)
                JOIN {{schema}}.inv_header h ON h.company_id=:companyId
                  AND (s."invHeaderCode" IS NULL OR h.code=s."invHeaderCode")
                  AND (s."invHeaderCode" IS NOT NULL OR (
                    h.transaction=:transaction AND h.trans_type=:transType AND h.status=:status
                    AND COALESCE(h.canceled,false)=false AND h.ref_type IS DISTINCT FROM :cancelType))
                WHERE (s."productionOrderId" IS NULL AND s."productionOrderCode" IS NULL)
                   OR EXISTS (SELECT 1 FROM {{schema}}.inv_transaction t
                       WHERE t.company_id=h.company_id AND t.inv_header_id=h.id
                         AND t.status<>:inactive
                         AND (s."productionOrderId" IS NULL
                           OR COALESCE(t.prd_ord_id,h.production_order_id)=s."productionOrderId")
                         AND (s."productionOrderCode" IS NULL
                           OR COALESCE(t.prd_ord_code,h.production_order_code)=s."productionOrderCode"))
                ORDER BY h.id,s."requestIndex" LIMIT :limit
                """), Map.of("companyId", context.getCompanyId(), "selectors", json(selectors),
                "limit", MAX_HEADERS + 1,
                "transaction", ApplicationConstants.TransactionType.GR.getValue(),
                "transType", ApplicationConstants.TransactionType.GR_PROD.getValue(),
                "status", ApplicationConstants.STATUS_APPROVED,
                "inactive", ApplicationConstants.STATUS_INACTIVE,
                "cancelType", ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue()),
                (row, index) -> new HeaderMatch(
                        row.getInt("requestIndex"),
                        row.getLong("id")
                ));
    }

    public List<Header> lockHeaders(RequestContext context, List<Long> ids) {
        // Thứ tự Redis header trước, SQL header theo ID rồi mới SQL transaction để đồng bộ với writer workflow/hủy.
        return jdbc.query(sql("""
                SELECT h.*, EXISTS (SELECT 1 FROM {{schema}}.inv_header c
                    WHERE c.company_id=h.company_id AND c.ref_code=h.code AND c.ref_type=:cancelType
                      AND c.status IN (:liveStatuses)) AS cancellation_exists
                FROM {{schema}}.inv_header h
                WHERE h.company_id=:companyId AND h.id IN (:ids)
                ORDER BY h.id FOR UPDATE OF h
                """), Map.of("companyId", context.getCompanyId(), "ids", ids,
                "cancelType", ApplicationConstants.RefType.DOCUMENT_CANCEL.getValue(),
                "liveStatuses", List.of(ApplicationConstants.STATUS_NEW, ApplicationConstants.STATUS_PENDING,
                        ApplicationConstants.STATUS_APPROVED)), (row, index) -> new Header(
                        row.getLong("id"),
                        row.getString("code"),
                        number(row, "version"),
                        row.getString("transaction"),
                        row.getString("trans_type"),
                        row.getObject("status", Integer.class),
                        row.getBoolean("canceled"),
                        row.getString("ref_type"),
                        number(row, "production_order_id"),
                        row.getString("production_order_code"),
                        row.getBigDecimal("total_amount"),
                        row.getBoolean("cancellation_exists")
                ));
    }

    /** Giai đoạn 2: query cũ JOIN Item Kho, giữ để đối chiếu.
    public List<Line> lockLines(RequestContext context, List<Long> headerIds) {
        // Đọc đủ dòng phiếu và tên hàng cùng query, giữ company ở cả JOIN để không lộ danh mục tenant khác.
        // LEFT JOIN giữ được dòng lịch sử khi danh mục thiếu; lỗi vẫn chỉ rõ phiếu và tham chiếu nguồn.
        return jdbc.query(sql("""
                SELECT t.*, s.id IS NOT NULL AS snapshot_exists,
                    s.unit_cost AS applied_unit_cost, s.total_amount AS applied_total_amount,
                    i.code AS item_code, i.name AS item_name
                FROM {{schema}}.inv_transaction t
                LEFT JOIN {{schema}}.item i ON i.company_id=t.company_id AND i.id=t.item_id
                LEFT JOIN {{schema}}.production_cost_snapshot s
                  ON s.company_id=t.company_id AND s.inv_transaction_id=t.id
                WHERE t.company_id=:companyId AND t.inv_header_id IN (:headerIds) AND t.status<>:inactive
                ORDER BY t.id LIMIT :limit FOR UPDATE OF t
                """), Map.of("companyId", context.getCompanyId(), "headerIds", headerIds,
                "limit", MAX_LOADED_LINES + 1, "inactive", ApplicationConstants.STATUS_INACTIVE),
                (row, index) -> new Line(
                row.getLong("id"), row.getLong("inv_header_id"), number(row, "version"), number(row, "ref_id"),
                row.getString("ref_type"), number(row, "prd_ord_id"), row.getString("prd_ord_code"),
                row.getBigDecimal("quantity"), row.getBigDecimal("unit_cost"), row.getBigDecimal("total_amount"),
                row.getBoolean("snapshot_exists"), row.getBigDecimal("applied_unit_cost"),
                row.getBigDecimal("applied_total_amount"),
                row.getString("unit")));
    }
     */
    public List<Line> lockLines(RequestContext context, List<Long> headerIds) {
        // Dòng phiếu và snapshot giá giữ trong Kho; caller nạp mã/tên Item theo batch MD sau khi đọc xong.
        return jdbc.query(sql("""
                SELECT t.*,
                       s.id IS NOT NULL AS snapshot_exists,
                       s.unit_cost AS applied_unit_cost,
                       s.total_amount AS applied_total_amount
                FROM {{schema}}.inv_transaction t
                LEFT JOIN {{schema}}.production_cost_snapshot s
                  ON s.company_id = t.company_id
                 AND s.inv_transaction_id = t.id
                WHERE t.company_id = :companyId
                  AND t.inv_header_id IN (:headerIds)
                  AND t.status <> :inactive
                ORDER BY t.id
                LIMIT :limit
                FOR UPDATE OF t
                """), Map.of("companyId", context.getCompanyId(), "headerIds", headerIds,
                "limit", MAX_LOADED_LINES + 1, "inactive", ApplicationConstants.STATUS_INACTIVE),
                (row, index) -> new Line(
                        row.getLong("id"),
                        row.getLong("inv_header_id"),
                        number(row, "version"),
                        number(row, "ref_id"),
                        row.getString("ref_type"),
                        number(row, "prd_ord_id"),
                        row.getString("prd_ord_code"),
                        row.getBigDecimal("quantity"),
                        row.getBigDecimal("unit_cost"),
                        row.getBigDecimal("total_amount"),
                        row.getBoolean("snapshot_exists"),
                        row.getBigDecimal("applied_unit_cost"),
                        row.getBigDecimal("applied_total_amount"),
                        row.getString("unit"),
                        number(row, "item_id")
                ));
    }

    public List<Accounting> lockAccountings(RequestContext context, List<Long> transactionIds) {
        // Khóa sau header/transaction, theo ID tăng dần. Chỉ cặp actual gốc; COGS/variance là bút toán độc lập.
        return jdbc.query(sql("""
                SELECT a.*, s.accounting_snapshot IS NOT NULL AS snapshot_captured
                FROM {{schema}}.inv_accounting a
                LEFT JOIN {{schema}}.production_cost_snapshot s
                  ON s.company_id=a.company_id AND s.inv_transaction_id=a.inv_transaction_id
                WHERE a.company_id=:companyId AND a.inv_transaction_id IN (:transactionIds)
                  AND a.status<>:inactive AND NULLIF(BTRIM(a.ref_type),'') IS NULL
                ORDER BY a.id LIMIT :limit FOR UPDATE OF a
                """), Map.of("companyId", context.getCompanyId(), "transactionIds", transactionIds,
                "inactive", ApplicationConstants.STATUS_INACTIVE, "limit", MAX_ACCOUNTING_ROWS + 1),
                (row, index) -> new Accounting(
                        row.getLong("id"),
                        row.getLong("inv_transaction_id"),
                        number(row, "version"),
                        number(row, "lot_transaction_id"),
                        row.getString("type"),
                        row.getString("accounting"),
                        row.getBigDecimal("amount"),
                        row.getBoolean("snapshot_captured")
                ));
    }

    public void insertSnapshots(RequestContext context, Long batchId, List<Change> changes) {
        // Snapshot raw JSON chụp trực tiếp row DB trước UPDATE: giữ nguyên null và giá trị tiền đã lưu,
        // không đi qua getter getTotalAmount() vốn tự tính lại. Lỗi bất kỳ bước sau rollback cả snapshot.
        int count = jdbc.update(sql("""
                INSERT INTO {{schema}}.production_cost_snapshot
                    (id,batch_id,company_id,inv_header_id,inv_header_code,inv_transaction_id,
                     old_unit_cost,old_total_amount,old_header_total_amount,unit_cost,total_amount,
                     header_snapshot,transaction_snapshot,request_snapshot,create_by,create_date)
                SELECT x."snapshotId",:batchId,t.company_id,h.id,h.code,t.id,
                    t.unit_cost,t.total_amount,h.total_amount,x."unitCost",x."totalAmount",
                    to_jsonb(h),to_jsonb(t),x.request,:requester,:requestTime
                FROM jsonb_to_recordset(CAST(:changes AS jsonb)) AS x(
                    id bigint,version bigint,"snapshotId" bigint,"unitCost" numeric,"totalAmount" numeric,request jsonb)
                JOIN {{schema}}.inv_transaction t ON t.id=x.id AND t.company_id=:companyId
                  AND COALESCE(t.version,0)=x.version AND t.unit_cost IS NULL
                  AND t.status<>:inactive
                JOIN {{schema}}.inv_header h ON h.id=t.inv_header_id AND h.company_id=t.company_id
                """), bindings(context, changes).addValue("batchId", batchId));
        requireCount(count, changes.size());
    }

    public void updateCosts(RequestContext context, List<Change> changes) {
        // Một UPDATE cho cả lô, bảo vệ NULL/version lần cuối; không thay quantity, LSX, lô hoặc WAC.
        int count = jdbc.update(sql("""
                UPDATE {{schema}}.inv_transaction t
                SET unit_cost=x."unitCost",total_amount=x."totalAmount",update_by=:requester,
                    modified_date=:requestTime,version=COALESCE(t.version,0)+1
                FROM jsonb_to_recordset(CAST(:changes AS jsonb)) AS x(
                    id bigint,version bigint,"unitCost" numeric,"totalAmount" numeric)
                WHERE t.company_id=:companyId AND t.id=x.id
                  AND COALESCE(t.version,0)=x.version AND t.unit_cost IS NULL
                  AND t.status<>:inactive
                """), bindings(context, changes));
        requireCount(count, changes.size());
    }

    public void snapshotAccountings(RequestContext context, List<AccountingChange> accounts) {
        // Chụp đúng các row đã khóa trước mọi UPDATE tiền. Snapshot giá từ phiên bản cũ được bổ sung kế toán
        // đúng một lần, kèm người/thời điểm chụp riêng; không viết lại snapshot giá/header/request ban đầu.
        int count = jdbc.update(sql("""
                UPDATE {{schema}}.production_cost_snapshot s
                SET accounting_snapshot=original.rows, accounting_snapshot_by=:requester,
                    accounting_snapshot_date=:requestTime
                FROM (
                    SELECT a.inv_transaction_id, jsonb_agg(to_jsonb(a) ORDER BY a.id) AS rows
                    FROM jsonb_to_recordset(CAST(:changes AS jsonb)) AS x(
                        id bigint,"transactionId" bigint,version bigint,amount numeric)
                    JOIN {{schema}}.inv_accounting a ON a.id=x.id AND a.company_id=:companyId
                      AND a.inv_transaction_id=x."transactionId" AND COALESCE(a.version,0)=x.version
                      AND a.status<>:inactive AND NULLIF(BTRIM(a.ref_type),'') IS NULL
                    GROUP BY a.inv_transaction_id HAVING COUNT(*)=2
                ) original
                WHERE s.company_id=:companyId AND s.inv_transaction_id=original.inv_transaction_id
                  AND s.accounting_snapshot IS NULL
                """), bindings(context, accounts));
        requireCount(count, (int) accounts.stream().map(AccountingChange::transactionId)
                .distinct().count());
    }

    public void updateAccountings(RequestContext context, List<AccountingChange> changes) {
        // Cả Nợ/Có nhận actual total_amount của dòng, không phải unitCost. Chỉ patch tiền/audit/version;
        // giữ nguyên tài khoản, COA/SOB, dimension, ref_type, trạng thái và liên kết nguồn đã được duyệt.
        int count = jdbc.update(sql("""
                UPDATE {{schema}}.inv_accounting a
                SET amount=x.amount, update_by=:requester, modified_date=:requestTime,
                    version=COALESCE(a.version,0)+1
                FROM jsonb_to_recordset(CAST(:changes AS jsonb)) AS x(
                    id bigint,"transactionId" bigint,version bigint,amount numeric)
                WHERE a.company_id=:companyId AND a.id=x.id AND a.inv_transaction_id=x."transactionId"
                  AND COALESCE(a.version,0)=x.version AND a.status<>:inactive
                  AND NULLIF(BTRIM(a.ref_type),'') IS NULL
                """), bindings(context, changes));
        requireCount(count, changes.size());
    }

    public void updateHeaderTotals(RequestContext context, List<Patch> patches) {
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            // Writer chung batch một lần cuối, chỉ patch tổng tiền và audit/version, không ghi đè cột khác.
            headerWriter.patchAll(connection, context, patches);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private MapSqlParameterSource bindings(RequestContext context, List<?> changes) {
        return new MapSqlParameterSource("companyId", context.getCompanyId())
                .addValue("requester", context.getRequester())
                .addValue("requestTime", Timestamp.from(context.getRequestTime()))
                .addValue("inactive", ApplicationConstants.STATUS_INACTIVE)
                .addValue("changes", json(changes));
    }

    private void requireCount(int actual, int expected) {
        if (actual != expected) {
            throw new BusinessException(ProductionCostValidation.CONCURRENT_CHANGE);
        }
    }

    private String json(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Cannot serialize production cost batch", failure);
        }
    }

    private String sql(String statement) {
        return statement.replace("{{schema}}", schema);
    }

    private static Long number(ResultSet row, String column) throws SQLException {
        return row.getObject(column, Long.class);
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
