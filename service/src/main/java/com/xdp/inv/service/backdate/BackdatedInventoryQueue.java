package com.xdp.inv.service.backdate;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import lombok.extern.slf4j.Slf4j;
import org.springframework.aot.hint.annotation.RegisterReflectionForBinding;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Value;
import lombok.RequiredArgsConstructor;

import java.sql.Connection;
import java.sql.Savepoint;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Outbox nằm trong transaction ghi sổ; rollback phiếu cũng rollback yêu cầu replay.
 */
@Service
@RequiredArgsConstructor
@Slf4j
@RegisterReflectionForBinding(BackdatedInventoryQueue.Posting.class)
public class BackdatedInventoryQueue {
    public static final String TYPE = "INV-BACKDATE";

    public record Posting(Long id, String code, Long version, Instant date, boolean posted) {
    }

    public record Committed(Long companyId) {
    }

    public record EnrollmentFailed(Long companyId, List<Posting> documents) {
    }

    private final ObjectMapper mapper;
    private final ApplicationEventPublisher events;
    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema = "scm_inv_service";

    public void record(Connection connection, RequestContext context, List<Posting> documents) {
        List<Posting> posted = documents.stream().filter(Posting::posted).toList();
        if (posted.isEmpty()) {
            return;
        }
        try {
            if (connection.getAutoCommit()) {
                if (recordRows(connection, context.getCompanyId(), posted, false)) {
                    events.publishEvent(new Committed(context.getCompanyId()));
                }
                return;
            }
            Savepoint savepoint = connection.setSavepoint();
            boolean queued;
            try {
                queued = recordRows(connection, context.getCompanyId(), posted, false);
            } catch (RuntimeException failure) {
                // PostgreSQL đánh dấu cả transaction lỗi sau SQL timeout/DDL thiếu. Rollback về savepoint trước khi ghi phiếu.
                connection.rollback(savepoint);
                connection.releaseSavepoint(savepoint);
                log.warn("BACKDATE_ENROLLMENT_DEFERRED companyId={} documents={}", context.getCompanyId(), posted,
                        failure);
                events.publishEvent(new EnrollmentFailed(context.getCompanyId(), posted));
                return;
            }
            connection.releaseSavepoint(savepoint);
            if (queued) {
                events.publishEvent(new Committed(context.getCompanyId()));
            }
        } catch (SQLException failure) {
            throw new IllegalStateException("Không khôi phục được transaction ghi sổ sau khi đăng ký replay", failure);
        }
    }

    void recordCommitted(Connection connection, EnrollmentFailed event) {
        recordRows(connection, event.companyId(), event.documents(), true);
    }

    private boolean recordRows(Connection connection, Long companyId, List<Posting> posted, boolean committed) {
        String payload;
        try {
            payload = mapper.writeValueAsString(posted);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Không thể ghi yêu cầu tính lại lịch sử kho", failure);
        }
        // Một SELECT cho toàn batch, chỉ so nhóm hàng liên quan. Không query theo từng dòng.
        NamedParameterJdbcTemplate jdbc =
                new NamedParameterJdbcTemplate(new SingleConnectionDataSource(connection, true));
        // Mỗi lệnh tối đa một giây chờ query/lock, kể cả DDL đang khóa bảng queue.
        jdbc.getJdbcTemplate().setQueryTimeout(1);
        List<Map<String, Object>> candidates = jdbc.queryForList(sql("""
                WITH incoming AS (
                  SELECT * FROM jsonb_to_recordset(CAST(:documents AS jsonb))
                    AS d(id bigint,code text,version bigint,date timestamptz,posted boolean)
                ), postings AS (
                  SELECT d.id,d.code,d.version,CASE WHEN :committed THEN old.trans_date ELSE d.date END date
                  FROM incoming d LEFT JOIN scm_inv_service.inv_header old
                    ON old.company_id=:cid AND old.id=d.id
                  WHERE (:committed AND old.status=1 AND old.code=d.code AND
                    COALESCE(old.data::text,'') !~ '"wms(Gi|Transfer)ExecutionState"[[:space:]]*:[[:space:]]*"RELEASED"')
                    OR (NOT :committed AND (old.id IS NULL OR old.status<>1 OR
                    COALESCE(old.data::text,'') ~ '"wms(Gi|Transfer)ExecutionState"[[:space:]]*:[[:space:]]*"RELEASED"'))
                ), affected AS (
                  SELECT DISTINCT d.id,t.item_id FROM postings d JOIN scm_inv_service.inv_transaction t
                    ON t.company_id=:cid AND t.inv_header_id=d.id AND t.status<>0
                  UNION SELECT DISTINCT d.id,t.item_id FROM postings d JOIN scm_inv_service.lot_transaction t
                    ON t.company_id=:cid AND t.inv_header_id=d.id AND t.status<>0
                ), latest_posted AS (
                  SELECT a.item_id,MAX(h.trans_date) latest_date
                  FROM (SELECT DISTINCT item_id FROM affected) a JOIN scm_inv_service.inv_transaction t
                    ON t.company_id=:cid AND t.item_id=a.item_id AND t.status<>0
                  JOIN scm_inv_service.inv_header h ON h.company_id=:cid AND h.id=t.inv_header_id
                    AND h.status=1
                  WHERE COALESCE(h.data::text,'') !~ '"wms(Gi|Transfer)ExecutionState"[[:space:]]*:[[:space:]]*"RELEASED"'
                  GROUP BY a.item_id
                ), latest_batch AS (
                  SELECT a.item_id,MAX(d.date) latest_date FROM affected a JOIN postings d ON d.id=a.id
                  GROUP BY a.item_id
                ), latest AS (
                  SELECT a.id,MAX(GREATEST(p.latest_date,b.latest_date)) latest_date FROM affected a
                  LEFT JOIN latest_posted p ON p.item_id=a.item_id JOIN latest_batch b ON b.item_id=a.item_id
                  GROUP BY a.id
                )
                SELECT d.id,d.code,d.version,d.date,m.latest_date,
                       jsonb_agg(DISTINCT a.item_id)::text item_ids
                FROM postings d JOIN affected a ON a.id=d.id
                LEFT JOIN latest m ON m.id=d.id
                WHERE d.date<m.latest_date OR d.date<date_trunc('month',CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')
                    AT TIME ZONE 'Asia/Ho_Chi_Minh'
                GROUP BY d.id,d.code,d.version,d.date,m.latest_date
                """), Map.of("cid", companyId, "documents", payload, "committed", committed));
        if (candidates.isEmpty()) {
            return false;
        }
        List<Map<String, Object>> logs = candidates.stream().map(row -> Map.<String, Object>of(
                "id", SnowflakeId.getInstance().nextId(), "code", row.get("code"),
                "replay_key", "posted:" + row.get("id") + ":" + Objects.toString(row.get("version"), "0"),
                "header_id", row.get("id"), "date", ((Timestamp) row.get("date")).toInstant().toString(),
                // Mọi job backdate phải dựng lại checkpoint, kể cả lùi ngày trong tháng đang mở.
                "monthly", true, "item_ids", row.get("item_ids"))).toList();
        String logPayload;
        try {
            logPayload = mapper.writeValueAsString(logs);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Không thể chuẩn bị hàng đợi lịch sử kho", failure);
        }
        jdbc.update(sql("""
                INSERT INTO scm_inv_service.log_sync_data
                  (id,company_id,code,type,method,state,status,start_date,end_date,create_date,modified_date,
                   create_by,update_by,version,replay_key,replay_payload)
                SELECT p.id,:cid,p.code,'INV-BACKDATE','inventory.backdate.replay','INIT',1,
                  CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,CURRENT_TIMESTAMP,'system','system',0,p.replay_key,
                  jsonb_build_object('headerId',p.header_id,'date',p.date,'itemIds',p.item_ids::jsonb,
                    'refreshMonthly',p.monthly,'attempts',0)
                FROM jsonb_to_recordset(CAST(:logs AS jsonb)) AS p
                  (id bigint,code text,replay_key text,header_id bigint,date text,item_ids text,monthly boolean)
                ON CONFLICT (company_id,replay_key) WHERE replay_key IS NOT NULL DO NOTHING
                """), Map.of("cid", companyId, "logs", logPayload));
        return true;
    }

    private String sql(String statement) {
        if (!schema.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
            throw new IllegalStateException("Invalid Inventory schema");
        }
        return statement.replace("scm_inv_service.", schema + ".");
    }
}
