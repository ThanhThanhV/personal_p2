package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.service.inventory.InventoryResyncScope;
import com.xdp.inv.service.header.InvHeaderWriter;
import com.xdp.inv.service.header.InvHeaderWriter.Patch;
import com.xdp.lib.dto.RequestContext;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.PreparedStatementCallback;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Repository;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.sql.Savepoint;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static com.xdp.inv.migrate.service.revalue.RevalueRows.JSON;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.error;

/** JDBC theo tập. Không SELECT/UPDATE/save theo từng phiếu, transaction hoặc movement. */
@Repository
@RequiredArgsConstructor
class InventoryRevalueRepository {

    private static final int SNAPSHOT_LIMIT = 200_000;
    private static final Set<String> WORKSPACE_TABLES = Set.of("item_site", "item_site_history", "item_warehouse",
            "item_warehouse_history", "lot_master", "lot_history");

    private static final List<String> ITEM_TABLES = List.of("item", "item_exchange", "lot_transaction",
            "item_site", "item_site_history", "item_warehouse", "item_warehouse_history", "lot_master",
            "lot_history", "warehouse_monthly_summary");

    // Chỉ pha stage workspace dùng projection gọn. Merge/revalue vẫn đọc full before-image để audit/digest.
    private static final Map<String, List<String>> RECOVERY_COLUMNS = Map.ofEntries(
            Map.entry("inv_header", List.of("id", "company_id", "status", "version", "code", "transaction",
                    "trans_type",
                    "type", "ref_type", "ref_code", "trans_date", "create_date", "canceled", "currency", "data")),
            Map.entry("inv_transaction", List.of("id", "company_id", "status", "version", "inv_header_id", "item_id",
                    "site_id", "warehouse_id", "location_id", "lot_id", "quantity", "unit", "base_unit",
                    "base_quantity",
                    "unit_cost", "total_amount", "standard_cost", "cost_variance_amount", "pricing_method", "ref_id",
                    "create_date", "data")),
            Map.entry("item", List.of("id", "company_id", "status", "code", "name", "unit", "pricing_method")),
            Map.entry("config", List.of("id", "company_id", "status", "create_date", "config")),
            Map.entry("lot_transaction", List.of("id", "company_id", "status", "version", "inv_header_id",
                    "inv_transaction_id", "item_id", "site_id", "warehouse_id", "location_id", "lot_id", "unit",
                    "quantity", "unit_cost", "unit_cost_at_time", "ref_type", "ref_code")),
            Map.entry("item_site", List.of("id", "company_id", "status", "version", "item_id", "site_id", "unit",
                    "available", "unit_cost", "average_cost", "last_cost")),
            Map.entry("item_site_history", List.of("id", "company_id", "status", "version", "item_id", "site_id",
                    "item_site_id", "inv_header_id", "unit", "command", "quantity", "available", "average_cost",
                    "last_cost", "transaction_ids", "old_data")),
            Map.entry("item_warehouse", List.of("id", "company_id", "status", "item_id", "site_id", "warehouse_id",
                    "location_id", "unit", "on_hand", "available", "allocated")),
            Map.entry("item_warehouse_history", List.of("id", "company_id", "status", "version", "item_id", "site_id",
                    "warehouse_id", "location_id", "item_warehouse_id", "inv_header_id", "inv_transaction_id",
                    "lot_transaction_id", "command", "quantity", "on_hand", "available", "allocated", "old_data")),
            Map.entry("lot_master", List.of("id", "company_id", "status", "version", "item_id", "site_id",
                    "warehouse_id",
                    "location_id", "available", "unit_cost", "total_amount")),
            Map.entry("lot_history", List.of("id", "company_id", "status", "version", "lot_id", "item_id", "site_id",
                    "warehouse_id", "location_id", "inv_header_id", "inv_transaction_id", "command", "quantity",
                    "available", "unit_cost", "total_amount", "old_data")));

    private static final Map<String, List<String>> MONEY_FIELDS = Map.of(
            "inv_transaction", List.of("unit_cost", "total_amount", "cost_variance_amount", "data"),
            "lot_transaction", List.of("unit_cost", "unit_cost_at_time"),
            "item_site", List.of("unit_cost", "average_cost", "last_cost"),
            "item_site_history", List.of("average_cost", "last_cost", "old_data"),
            "lot_master", List.of("unit_cost", "total_amount"),
            "lot_history", List.of("unit_cost", "total_amount", "old_data"),
            "item_warehouse_history", List.of("old_data"),
            "inv_accounting", List.of("amount"),
            "warehouse_monthly_summary", List.of("opening_qty", "import_qty", "export_qty", "closing_qty",
                    "opening_amount", "import_amount", "export_amount",
                    "closing_amount", "average_cost"));

    private final NamedParameterJdbcTemplate jdbc;
    private final DataSource dataSource;
    private final InvHeaderWriter headerWriter;

    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema;

    static InventoryRevalueRepository recovery(NamedParameterJdbcTemplate jdbc, InvHeaderWriter writer) {
        InventoryRevalueRepository repository = new InventoryRevalueRepository(jdbc,
                jdbc.getJdbcTemplate().getDataSource(), writer);
        repository.schema = "scm_inv_service";
        return repository;
    }

    Map<String, Object> params(long companyId, Collection<Long> itemIds) {
        return Map.of("companyId", companyId, "itemIds", InventoryResyncScope.bindIds(itemIds));
    }

    List<ObjectNode> roots(long companyId, List<String> codes) {
        // Resolve cả header/dòng một lần; không fallback sang phiếu tenant khác khi code không tìm thấy.
        return jdbc.query(sql("""
                SELECT to_jsonb(t) AS row_data FROM {{s}}.inv_transaction t
                JOIN {{s}}.inv_header h ON h.company_id=t.company_id AND h.id=t.inv_header_id
                WHERE h.company_id=:companyId AND h.code IN (:codes) AND t.status<>0
                ORDER BY h.id,t.id
                """), Map.of("companyId", companyId, "codes", codes),
                (row, index) -> parse(row.getString("row_data")));
    }

    RevalueRows snapshot(long companyId, Collection<Long> itemIds) {
        return snapshot(companyId, itemIds, false, true, false);
    }

    RevalueRows sourceProof(long companyId, Collection<Long> itemIds) {
        return snapshot(companyId, itemIds, false, true, true);
    }

    RevalueRows workspaceSnapshot(long companyId, Collection<Long> itemIds, boolean includeSummaries) {
        return snapshot(companyId, itemIds, true, includeSummaries, false);
    }

    RevalueRows publishedWorkspaceProof(long companyId, Collection<Long> itemIds) {
        return snapshot(companyId, itemIds, true, true, true);
    }

    private RevalueRows snapshot(long companyId, Collection<Long> itemIds, boolean workspace, boolean includeSummaries,
                                 boolean proofOnly) {
        boolean recoveryOnly = workspace && !includeSummaries;
        /* Một statement tạo snapshot nhất quán cho cả nguồn, master/history, kế toán và checkpoint.
         * Lấy toàn kỳ của tập hàng, mọi site/kho; các dòng khác hàng cùng header vẫn có để tổng phiếu đúng.
         * LIMIT chung chặn vượt RAM, không âm thầm bỏ trang cuối rồi công bố đã tính hết. */
        StringBuilder union = new StringBuilder("""
                WITH headers AS (
                  SELECT h.id FROM {{s}}.inv_header h WHERE h.company_id=:companyId AND (
                    EXISTS (SELECT 1 FROM {{s}}.inv_transaction t WHERE t.company_id=h.company_id
                      AND t.inv_header_id=h.id AND t.item_id=ANY(CAST(:itemIds AS bigint[])))
                    OR EXISTS (SELECT 1 FROM {{s}}.lot_transaction l WHERE l.company_id=h.company_id
                      AND l.inv_header_id=h.id AND l.item_id=ANY(CAST(:itemIds AS bigint[]))))
                ), transactions AS (
                  SELECT t.* FROM {{s}}.inv_transaction t WHERE t.company_id=:companyId
                    AND t.inv_header_id IN (SELECT id FROM headers)
                )
                SELECT 'inv_header' AS table_name,%s AS row_data FROM {{s}}.inv_header h
                  WHERE h.company_id=:companyId AND h.id IN (SELECT id FROM headers)
                UNION ALL SELECT 'inv_transaction',%s FROM transactions t
                UNION ALL SELECT 'config',%s FROM {{s}}.config c
                  WHERE c.company_id=:companyId AND c.type='item_site' AND c.status=1
                """.formatted(proofOnly ? proofProjection("inv_header", "h", workspace) : projection("inv_header", "h", recoveryOnly, !workspace),
                proofOnly ? proofProjection("inv_transaction", "t", workspace) : projection("inv_transaction", "t", recoveryOnly, !workspace),
                proofOnly ? proofProjection("config", "c", workspace) : projection("config", "c", recoveryOnly, !workspace)));
        if (!recoveryOnly) {
            union.append("""
                     UNION ALL SELECT 'inv_accounting',%s FROM {{s}}.inv_accounting a
                      WHERE a.company_id=:companyId AND a.inv_transaction_id IN (SELECT id FROM transactions)
                    """.formatted(proofOnly ? proofProjection("inv_accounting", "a", workspace)
                        : projection("inv_accounting", "a", false, !workspace)));
        }
        // Chỉ dựng SQL từ danh sách bảng cố định do server sở hữu; không truy vấn trong vòng dữ liệu nghiệp vụ.
        for (String table : ITEM_TABLES) {
            if (!includeSummaries && "warehouse_monthly_summary".equals(table)) {
                continue;
            }
            if (recoveryOnly && "item_exchange".equals(table)) {
                continue;
            }
            String source = workspace && (table.startsWith("item_site") || table.startsWith("item_warehouse")
                    || table.startsWith("lot_master") || table.startsWith("lot_history")) ? "migrate_" + table : table;
            String predicate = "item".equals(table) ? "id" : "item_id";
            union.append(" UNION ALL SELECT '").append(table).append("',")
                    .append(proofOnly ? proofProjection(table, "t", workspace)
                            : workspace && WORKSPACE_TABLES.contains(table) ? workspaceProjection(table, "t")
                            : workspace && "item".equals(table) ? referenceItemProjection("t")
                            : projection(table, "t", recoveryOnly, !workspace)).append(" FROM {{s}}.")
                    .append(source).append(" t WHERE t.company_id=:companyId AND t.").append(predicate)
                    .append("=ANY(CAST(:itemIds AS bigint[]))");
        }
        union.append(" LIMIT ").append(SNAPSHOT_LIMIT + 1);
        RevalueRows result = new RevalueRows();
        int[] count = {0};
        long[] characters = {0};
        jdbc.execute(sql(union.toString()), params(companyId, itemIds), (PreparedStatementCallback<Void>) statement -> {
            // Cursor PostgreSQL đọc 500 row/lượt trong transaction, tránh driver nạp cả resultset trước guard RAM.
            statement.setFetchSize(500);
            try (ResultSet row = statement.executeQuery()) {
                while (row.next()) {
                    if (++count[0] > SNAPSHOT_LIMIT) {
                        throw error("SCOPE_TOO_LARGE", "inventory", null,
                                "Phạm vi vượt " + SNAPSHOT_LIMIT + " bản ghi snapshot. Chia các nhóm hàng độc lập; "
                                        + "không chia cắt một chuỗi phụ thuộc hoặc commit theo trang.");
                    }
                    String json = row.getString("row_data");
                    characters[0] += json.length();
                    if (characters[0] > 32_000_000) {
                        throw error("SNAPSHOT_MEMORY_LIMIT", "inventory", null,
                                "Snapshot vượt 32 triệu ký tự JSON. Chia nhóm hàng độc lập; không cắt chuỗi hoặc commit từng phần.");
                    }
                    result.add(row.getString("table_name"), parse(json));
                }
            }
            return null;
        });
        return result;
    }

    private String projection(String table, String alias, boolean recoveryOnly, boolean sourceDigest) {
        if (!recoveryOnly) {
            if (!sourceDigest) {
                return "to_jsonb(" + alias + ")";
            }
            // Digest đi cùng full row trong một statement, nên luôn phản ánh đúng
            // snapshot đã dùng tính toán. Lượt fence chỉ tải id/digest để giữ khóa ngắn.
            return "to_jsonb(" + alias + ")||jsonb_build_object('_source_digest',md5(to_jsonb("
                    + alias + ")::text))";
        }
        List<String> fields = RECOVERY_COLUMNS.get(table);
        if (fields == null) {
            throw new IllegalArgumentException("Unsupported recovery projection: " + table);
        }
        // currency là thuộc tính tùy phiên bản legacy; full snapshot cũng chỉ có nếu schema đã lưu nó.
        return "jsonb_build_object(" + fields.stream().map(field -> "'" + field + "',"
                        + ("currency".equals(field) ? "to_jsonb(" + alias + ")->'currency'" : alias + "." + field))
                .collect(Collectors.joining(",")) + ")";
    }

    private String workspaceProjection(String table, String alias) {
        Set<String> fields = new LinkedHashSet<>(RECOVERY_COLUMNS.get(table));
        fields.add("unit");
        if ("lot_master".equals(table)) {
            fields.add("location_type");
        }
        String oldData = "(COALESCE(NULLIF(" + alias + ".old_data,''),'{}')::jsonb-'inventoryWacPublicationPlan')::text";
        String full = "to_jsonb(" + alias + ")";
        if ("lot_history".equals(table)) {
            full += "||jsonb_build_object('old_data'," + oldData + ")";
        }
        // Master/history là kết quả dựng, không cần mang mọi cột metadata vào RAM. Digest vẫn bảo vệ toàn row.
        // Full before-image của chứng từ/kế toán/checkpoint nguồn và revalue bảng chuẩn được giữ nguyên.
        return "jsonb_build_object(" + fields.stream().map(field -> "'" + field + "',"
                        + ("lot_history".equals(table) && "old_data".equals(field) ? oldData : alias + "." + field))
                .collect(Collectors.joining(",")) + ",'_row_digest'," + rowDigest(full, alias) + ")";
    }

    private String publicationProof(String table, String alias) {
        // Sau ghi chỉ cần dấu kiểm toàn dòng. Plan nằm ngoài digest để trạng thái APPLIED không tự làm stale.
        String full = "to_jsonb(" + alias + ")";
        if ("lot_history".equals(table)) {
            full += "||jsonb_build_object('old_data',"
                    + "(COALESCE(NULLIF(" + alias + ".old_data,''),'{}')::jsonb-'inventoryWacPublicationPlan')::text)";
        }
        return "jsonb_build_object('id'," + alias + ".id,'_row_digest',md5((" + full + ")::text))";
    }

    private String proofProjection(String table, String alias, boolean workspace) {
        if (workspace) {
            return publicationProof(table, alias);
        }
        return "jsonb_build_object('id'," + alias + ".id,'_source_digest',md5(to_jsonb(" + alias + ")::text))";
    }

    private String referenceItemProjection(String alias) {
        return "jsonb_build_object(" + RECOVERY_COLUMNS.get("item").stream()
                .map(field -> "'" + field + "'," + alias + "." + field).collect(Collectors.joining(","))
                + ",'_row_digest'," + rowDigest("to_jsonb(" + alias + ")", alias) + ")";
    }

    private String rowDigest(String full, String alias) {
        // Epoch tránh digest đổi chỉ vì hai connection serialize timestamp theo offset khác nhau.
        return "md5((((" + full + ")-'create_date'-'modified_date')||jsonb_build_object("
                + "'create_date',EXTRACT(EPOCH FROM " + alias + ".create_date),"
                + "'modified_date',EXTRACT(EPOCH FROM " + alias + ".modified_date)))::text)";
    }

    void lockCompany(long companyId) {
        Boolean acquired = jdbc.queryForObject("SELECT pg_try_advisory_xact_lock(:companyId)",
                Map.of("companyId", companyId), Boolean.class);
        if (!Boolean.TRUE.equals(acquired)) {
            throw error("COMPANY_VALUATION_BUSY", "inventory", null,
                    "Công ty đang có thao tác migrate/định giá khác giữ khóa. Chưa ghi dữ liệu; chờ thao tác đó xong rồi check lại.");
        }
    }

    boolean auditReady() {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT to_regclass(:runTable) IS NOT NULL AND to_regclass(:changeTable) IS NOT NULL
                """, Map.of("runTable", schema + ".inventory_revaluation_run",
                "changeTable", schema + ".inventory_revaluation_change"), Boolean.class));
    }

    Set<Long> protectedItems(long companyId) {
        return new HashSet<>(jdbc.queryForList(sql("""
                SELECT DISTINCT item_id FROM {{s}}.inv_transaction
                WHERE company_id=:companyId AND status<>0
                  AND POSITION('"inventoryRevaluationEngine"' IN COALESCE(data::text,''))>0
                """), Map.of("companyId", companyId), Long.class));
    }

    void limitBackdatedPublicationTime() {
        jdbc.getJdbcTemplate().execute("SET LOCAL lock_timeout='150ms'");
        jdbc.getJdbcTemplate().execute("SET LOCAL statement_timeout='2s'");
    }

    boolean hasClosedSummary(long companyId, LocalDate month) {
        return Boolean.TRUE.equals(jdbc.queryForObject(sql("""
                SELECT EXISTS (SELECT 1 FROM {{s}}.warehouse_monthly_summary
                  WHERE company_id=:companyId AND month_date=:month AND status=1 AND closed IS TRUE)
                """), Map.of("companyId", companyId, "month", month), Boolean.class));
    }

    void publicationFence() {
        /* Redis bảo vệ writer stock hiện hữu. Fence SQL ngắn tại điểm publish còn chặn INSERT phantom
         * từ writer legacy không cùng namespace khóa. NOWAIT: gặp writer khác thì fail/recheck, không chờ vô hạn.
         * Không giữ table lock trong bước tính toán hoặc gọi MD/PO; chỉ so digest, ghi batch và commit. */
        jdbc.update(sql("""
                LOCK TABLE {{s}}.inv_header,{{s}}.inv_transaction,{{s}}.lot_transaction,
                  {{s}}.inv_accounting,{{s}}.item_site,{{s}}.item_site_history,{{s}}.item_warehouse,
                  {{s}}.item_warehouse_history,{{s}}.lot_master,{{s}}.lot_history,
                  {{s}}.warehouse_monthly_summary,{{s}}.item,{{s}}.item_exchange,{{s}}.config
                IN SHARE ROW EXCLUSIVE MODE NOWAIT
                """), Map.of());
    }

    void trialWrite(RequestContext context, List<RevalueRows.Change> changes,
                    Runnable validateSource, Runnable trialAudit) {
        /* Check chạy đúng SQL/writer cuối trong savepoint rồi rollback, kể cả lỗi partition/constraint.
         * Khóa publish lấy sau savepoint cũng được PostgreSQL nhả khi rollback savepoint.
         * Audit cũng ghi thử để bắt schema/ràng buộc audit sai rồi rollback cùng business.
         * Không commit audit, không DDL, không callback PO, không phát GL hoặc chạy lại approval. */
        Connection connection = DataSourceUtils.getConnection(dataSource);
        Savepoint savepoint = null;
        try {
            if (connection.getAutoCommit()) {
                throw error("TRANSACTION_REQUIRED", "inventory", null, "Check cần transaction để hoàn tác mọi ghi thử.");
            }
            savepoint = connection.setSavepoint();
            publicationFence();
            validateSource.run();
            trialAudit.run();
            write(context, changes);
        } catch (SQLException failure) {
            throw error("TRIAL_DATABASE_FAILED", "inventory", null,
                    "Không tạo được điểm rollback cho check; chưa ghi dữ liệu.", failure);
        } finally {
            try {
                if (savepoint != null) {
                    connection.rollback(savepoint);
                    connection.releaseSavepoint(savepoint);
                }
            } catch (SQLException failure) {
                throw error("TRIAL_ROLLBACK_FAILED", "inventory", null,
                        "Check không hoàn tất rollback savepoint; toàn bộ transaction sẽ bị rollback.", failure);
            } finally {
                DataSourceUtils.releaseConnection(connection, dataSource);
            }
        }
    }

    ObjectNode applied(long companyId, String requestId) {
        List<ObjectNode> rows = jdbc.query(sql("""
                SELECT jsonb_build_object('payload_digest',payload_digest,'result',result) row_data
                FROM {{s}}.inventory_revaluation_run
                WHERE company_id=:companyId AND request_id=:requestId
                """), Map.of("companyId", companyId, "requestId", requestId),
                (row, index) -> parse(row.getString("row_data")));
        return rows.isEmpty() ? null : rows.getFirst();
    }

    void audit(RequestContext context, long runId, String requestId, String payloadDigest, String planDigest,
               ObjectNode request, ObjectNode response, List<RevalueRows.Change> changes) {
        Map<String, Object> parameters = new LinkedHashMap<>();
        parameters.put("companyId", context.getCompanyId());
        parameters.put("requester", context.getRequester());
        parameters.put("runId", runId);
        parameters.put("requestId", requestId);
        parameters.put("payloadDigest", payloadDigest);
        parameters.put("planDigest", planDigest);
        parameters.put("request", request.toString());
        parameters.put("result", response.toString());
        parameters.put("changes", changesJson(changes));
        // Before-images và kết quả APPLIED chỉ tồn tại nếu toàn bộ outer transaction commit.
        jdbc.update(sql("""
                WITH run AS (
                  INSERT INTO {{s}}.inventory_revaluation_run
                    (id,company_id,request_id,payload_digest,plan_digest,request_snapshot,result,create_by,create_date)
                  VALUES (:runId,:companyId,:requestId,:payloadDigest,:planDigest,CAST(:request AS jsonb),
                    CAST(:result AS jsonb),:requester,CURRENT_TIMESTAMP) RETURNING id
                )
                INSERT INTO {{s}}.inventory_revaluation_change
                  (run_id,company_id,table_name,row_id,row_version,before_data,changed_fields)
                SELECT run.id,:companyId,p.table_name,p.id,p.version,p.before_data,p.fields
                FROM run CROSS JOIN jsonb_to_recordset(CAST(:changes AS jsonb))
                  AS p(table_name text,id bigint,version bigint,before_data jsonb,fields jsonb)
                """), parameters);
    }

    void write(RequestContext context, List<RevalueRows.Change> changes) {
        write(context, changes, false);
    }

    void write(RequestContext context, List<RevalueRows.Change> changes, boolean repairTimeline) {
        /* Chỉ whitelist cột tiền/snapshot. Cùng một CTE ghi mọi nhóm bằng bind JSONB; row count/version
         * bắt buộc khớp trước khi chốt header. Không entity.save hoặc câu UPDATE theo từng movement. */
        StringBuilder statement = new StringBuilder("""
                WITH payload AS (
                  SELECT * FROM jsonb_to_recordset(CAST(:changes AS jsonb))
                    AS p(table_name text,id bigint,version bigint,before_data jsonb,fields jsonb)
                )
                """);
        int group = 0;
        for (Map.Entry<String, List<String>> entry : MONEY_FIELDS.entrySet()) {
            String table = entry.getKey();
            statement.append(",u").append(group++).append(" AS (UPDATE {{s}}.").append(table).append(" t SET ");
            List<String> columns = new ArrayList<>(entry.getValue());
            if (repairTimeline) {
                columns.addAll(switch (table) {
                    case "item_site_history" -> List.of("available");
                    case "lot_history" -> List.of("available", "inv_transaction_id");
                    case "item_warehouse_history" -> List.of("available", "on_hand");
                    default -> List.of();
                });
            }
            for (String column : columns) {
                statement.append(column).append("=v.").append(column).append(',');
            }
            statement.append("update_by=:requester,modified_date=CURRENT_TIMESTAMP,version=COALESCE(t.version,0)+1 ")
                    .append("FROM payload p CROSS JOIN LATERAL jsonb_populate_record(NULL::{{s}}.")
                    .append(table).append(",p.before_data||p.fields) v WHERE p.table_name='").append(table)
                    .append("' AND p.before_data<>'{}'::jsonb AND t.company_id=:companyId AND t.id=p.id ")
                    .append("AND COALESCE(t.version,0)=p.version RETURNING t.id)");
        }
        statement.append("""
                ,new_summary AS (
                  INSERT INTO {{s}}.warehouse_monthly_summary
                    (id,company_id,item_id,site_id,warehouse_id,location_id,location_type,month_date,unit,
                     opening_qty,import_qty,export_qty,closing_qty,opening_amount,import_amount,export_amount,
                     closing_amount,average_cost,closed,closed_date,status,version,create_by,update_by,create_date,modified_date)
                  SELECT v.id,:companyId,v.item_id,v.site_id,v.warehouse_id,v.location_id,v.location_type,v.month_date,v.unit,
                     v.opening_qty,v.import_qty,v.export_qty,v.closing_qty,v.opening_amount,v.import_amount,v.export_amount,
                     v.closing_amount,v.average_cost,true,CURRENT_TIMESTAMP,1,0,:requester,:requester,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP
                  FROM payload p CROSS JOIN LATERAL jsonb_populate_record(NULL::{{s}}.warehouse_monthly_summary,p.fields) v
                  WHERE p.table_name='warehouse_monthly_summary' AND p.before_data='{}'::jsonb RETURNING id
                )
                """);
        statement.append(" SELECT ");
        for (int i = 0; i < group; i++) {
            if (i > 0) {
                statement.append("+");
            }
            statement.append("(SELECT COUNT(*) FROM u").append(i).append(')');
        }
        statement.append("+(SELECT COUNT(*) FROM new_summary)");
        List<RevalueRows.Change> monetary = changes.stream().filter(change -> !"inv_header".equals(change.table())).toList();
        Long updated = jdbc.queryForObject(sql(statement.toString()), Map.of("changes", changesJson(monetary),
                "companyId", context.getCompanyId(), "requester", context.getRequester()), Long.class);
        if (updated == null || updated != monetary.size()) {
            throw error("VERSION_CONFLICT", "inventory", null,
                    "Dữ liệu thay đổi trong lúc ghi. Đã rollback toàn bộ; chạy check lại trước khi thử tiếp.");
        }
        writeHeaders(context, changes);
    }

    /** Whitelist workspace; history dựng sạch được phục hồi số dư theo ordinal, không sửa chứng từ nguồn. */
    void writeWorkspace(RequestContext context, List<RevalueRows.Change> changes) {
        Set<String> allowed = Set.of("item_site", "item_site_history", "lot_master", "lot_history", "item_warehouse_history");
        List<RevalueRows.Change> selected = changes.stream().filter(change -> allowed.contains(change.table()))
                .filter(change -> change.id() > 0).toList();
        if (!selected.isEmpty()) {
            StringBuilder sql = new StringBuilder("""
                    WITH payload AS (SELECT * FROM jsonb_to_recordset(CAST(:changes AS jsonb))
                      AS p(table_name text,id bigint,version bigint,fields jsonb))
                    """);
            int group = 0;
            for (String table : allowed.stream().sorted().toList()) {
                String target = "migrate_" + table;
                sql.append(",u").append(group++).append(" AS (UPDATE {{s}}.").append(target).append(" t SET ");
                for (String column : MONEY_FIELDS.get(table)) {
                    sql.append(column).append("=v.").append(column).append(',');
                }
                if (Set.of("item_site_history", "lot_history", "item_warehouse_history").contains(table)) {
                    sql.append("available=v.available,");
                }
                if ("item_warehouse_history".equals(table)) {
                    sql.append("on_hand=v.on_hand,");
                }
                sql.append("update_by=:requester,modified_date=CURRENT_TIMESTAMP,version=COALESCE(t.version,0)+1 ")
                        .append("FROM payload p CROSS JOIN LATERAL jsonb_populate_record(NULL::{{s}}.")
                        .append(target).append(",p.fields) v WHERE p.table_name='").append(table)
                        .append("' AND t.company_id=:companyId AND t.id=p.id ")
                        .append("AND COALESCE(t.version,0)=p.version RETURNING t.id)");
            }
            sql.append(" SELECT ");
            for (int i = 0; i < group; i++) {
                sql.append(i == 0 ? "" : "+").append("(SELECT COUNT(*) FROM u").append(i).append(')');
            }
            // Workspace chỉ cần các giá trị cuối được phép ghi; không gửi lại toàn bộ before-image/JSON nguồn.
            List<Map<String, Object>> payload = new ArrayList<>();
            for (RevalueRows.Change change : selected) {
                List<String> columns = new ArrayList<>(MONEY_FIELDS.get(change.table()));
                if (Set.of("item_site_history", "lot_history", "item_warehouse_history").contains(change.table())) {
                    columns.add("available");
                }
                if ("item_warehouse_history".equals(change.table())) {
                    columns.add("on_hand");
                }
                ObjectNode fields = change.before().deepCopy();
                fields.setAll(change.fields());
                fields.retain(columns);
                payload.add(Map.of("table_name", change.table(), "id", change.id(), "version", change.version(),
                        "fields", fields));
            }
            Long updated = jdbc.queryForObject(sql(sql.toString()), Map.of(
                    "changes", JSON.valueToTree(payload).toString(), "companyId", context.getCompanyId(),
                    "requester", context.getRequester()), Long.class);
            if (updated == null || updated != selected.size()) {
                throw error("VERSION_CONFLICT", "inventory", null,
                        "Nguồn/workspace thay đổi khi chốt giá. Toàn bộ thao tác phải rollback và dựng/check lại.");
            }
        }
    }

    private void writeHeaders(RequestContext context, List<RevalueRows.Change> changes) {
        List<Patch> headers = changes.stream().filter(change -> "inv_header".equals(change.table()))
                .map(change -> new Patch(change.id(), change.version(), Map.of("total_amount",
                        RevalueRows.decimal(change.fields(), "total_amount")))).toList();
        if (headers.isEmpty()) {
            return;
        }
        Connection connection = DataSourceUtils.getConnection(dataSource);
        try {
            headerWriter.patchAll(connection, context, headers);
        } catch (RuntimeException failure) {
            throw error("HEADER_WRITE_FAILED", "inv_header", null,
                    "Không chốt được tổng/version đầu phiếu ở bước ghi cuối. Các header bị ảnh hưởng="
                            + headers.stream().map(Patch::id).toList()
                            + ". Toàn bộ tiền, history, checkpoint và audit sẽ rollback; check lại sau khi đối soát.", failure);
        } finally {
            DataSourceUtils.releaseConnection(connection, dataSource);
        }
    }

    private String changesJson(List<RevalueRows.Change> changes) {
        return JSON.valueToTree(changes.stream().map(change -> Map.of("table_name", change.table(),
                "id", change.id(), "version", change.version(), "before_data", change.before(),
                "fields", change.fields())).toList()).toString();
    }

    private ObjectNode parse(String json) {
        try {
            return (ObjectNode) JSON.readTree(json);
        } catch (JsonProcessingException failure) {
            throw error("SNAPSHOT_INVALID", "inventory", null, "Không đọc được snapshot nguồn JSON.");
        }
    }

    private String sql(String statement) {
        if (schema == null || !schema.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
            throw new IllegalStateException("Schema Inventory không hợp lệ.");
        }
        return statement.replace("{{s}}", schema);
    }
}
