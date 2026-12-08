package com.xdp.inv.service.backdate;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.service.revalue.InventoryRevalueService;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.inv.service.RedisLockService;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.dao.DataAccessException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.sql.SQLException;
import java.sql.Connection;
import javax.sql.DataSource;

/**
 * Một worker/công ty; mỗi yêu cầu ghi lịch sử, audit và SUCCESS trong cùng transaction.
 */
@Service
@RequiredArgsConstructor
public class BackdatedInventoryWorker {
    private static final int RETRY_ADMISSION_TIMEOUT_SECONDS = 5;

    private final NamedParameterJdbcTemplate jdbc;
    private final PlatformTransactionManager manager;
    private final RedisLockService locks;
    private final InventoryRevalueService replayer;
    private final ObjectMapper mapper;
    @Value("${DB_SCHEMA:scm_inv_service}")
    private String schema = "scm_inv_service";

    void retryEnrollment(BackdatedInventoryQueue queue, BackdatedInventoryQueue.EnrollmentFailed event) {
        transaction().executeWithoutResult(status -> {
            DataSource source = jdbc.getJdbcTemplate().getDataSource();
            Connection connection = DataSourceUtils.getConnection(source);
            try {
                queue.recordCommitted(connection, event);
            } finally {
                DataSourceUtils.releaseConnection(connection, source);
            }
        });
    }

    public void drain(Long companyId) {
        // Khóa này nằm ngoài transaction; giữ cả trong transaction riêng ghi lỗi sau rollback replay.
        locks.executeMultiLock(List.of("lock:inventory-backdate:company:" + companyId), () -> {
            for (int count = 0; count < 20; count++) {
                List<Map<String, Object>> pending = jdbc.queryForList(sql("""
                        SELECT id,code FROM scm_inv_service.log_sync_data
                        WHERE company_id=:cid AND type='INV-BACKDATE' AND state='INIT' ORDER BY id LIMIT 1
                        """), Map.of("cid", companyId));
                if (pending.isEmpty()) {
                    break;
                }
                long id = ((Number) pending.getFirst().get("id")).longValue();
                try {
                    transaction().executeWithoutResult(status -> process(companyId, id));
                } catch (RuntimeException failure) {
                    // Phiếu đã commit từ trước. Lỗi replay không thể đảo trạng thái phê duyệt.
                    transaction().executeWithoutResult(status -> recordFailure(companyId, id, failure));
                    if (retryable(failure)) {
                        break;
                    }
                }
            }
            return null;
        }, 1, 200);
    }

    private void process(Long companyId, long id) {
        Map<String, Object> parameters = Map.of("cid", companyId, "id", id);
        List<String> rows = jdbc.queryForList(sql("""
                SELECT replay_payload::text FROM scm_inv_service.log_sync_data
                WHERE company_id=:cid AND id=:id AND type='INV-BACKDATE' AND state='INIT'
                FOR UPDATE NOWAIT
                """), parameters, String.class);
        if (rows.isEmpty()) {
            return;
        }
        JsonNode payload = read(rows.getFirst());
        Set<Long> items = new HashSet<>();
        payload.path("itemIds").forEach(item -> items.add(item.longValue()));
        jdbc.update(sql("""
                UPDATE scm_inv_service.log_sync_data SET state='RUNNING',start_date=clock_timestamp(),
                  modified_date=clock_timestamp(),update_by='system'
                WHERE company_id=:cid AND id=:id
                """), parameters);
        // Job cũ có thể lưu refreshMonthly=false. Luồng backdate hiện tại luôn chốt lại
        // WAC và checkpoint trong cùng transaction, không để tổng hợp tháng giữ số cũ.
        Map<String, Object> result = replayer.replayBackdated(RequestContext.of(companyId, "system"), id, items,
                true);
        jdbc.update(sql("""
                UPDATE scm_inv_service.log_sync_data SET state='SUCCESS',status=1,message_error=NULL,stack_trace=NULL,
                  end_date=clock_timestamp(),time_sync=EXTRACT(EPOCH FROM clock_timestamp()-start_date),
                  replay_payload=jsonb_set(replay_payload,'{result}',CAST(:result AS jsonb))
                    ||jsonb_build_object('attempts',COALESCE((replay_payload->>'attempts')::integer,0)+1),
                  modified_date=clock_timestamp(),update_by='system',version=COALESCE(version,0)+1
                WHERE company_id=:cid AND id=:id
                """), Map.of("cid", companyId, "id", id, "result", json(result)));
    }

    private void recordFailure(Long companyId, long id, RuntimeException failure) {
        String sqlState = sqlState(failure);
        boolean retry = retryable(failure);
        Map<String, Object> report = new LinkedHashMap<>();
        String detail;
        if (failure instanceof InventoryWorkspaceValidationException validation) {
            report.putAll(validation.getReport());
            detail = mapper.valueToTree(validation.getReport()).path("issues").path(0).path("message")
                    .asText(failure.getMessage());
        } else if (failure instanceof DataAccessException || sqlState != null) {
            detail = switch (sqlState == null ? "" : sqlState) {
                case "55P03", "40P01", "40001" -> "Có thao tác kho khác đang ghi dữ liệu; lần tính này đã hoàn tác.";
                case "57014" -> "Truy vấn vượt thời gian cho phép; lần tính này đã hoàn tác.";
                case "42P01", "42703" -> "Thiếu bảng hoặc cột. Kiểm tra phiên bản Flyway của tenant.";
                case "23505", "23514", "23502", "23503" ->
                        "Dữ liệu vi phạm ràng buộc PostgreSQL. Kiểm tra snapshot và audit nội bộ.";
                default -> "PostgreSQL chưa chấp nhận lần replay. Kiểm tra lỗi nội bộ theo mã job.";
            };
        } else {
            detail = failure.getMessage();
        }
        if (detail == null || detail.isBlank()) {
            detail = failure.getClass().getSimpleName();
        }
        report.put("stage", "REPLAY");
        report.put("jobId", id);
        report.put("companyId", companyId);
        report.put("exception", failure.getClass().getSimpleName());
        report.put("retryable", retry);
        if (sqlState != null) {
            report.put("sqlState", sqlState);
        }
        jdbc.update(sql("""
                UPDATE scm_inv_service.log_sync_data SET state=:state,status=:status,
                  message_error=:message,stack_trace=:trace,end_date=clock_timestamp(),
                  replay_payload=jsonb_set(replay_payload,'{lastError}',jsonb_build_object('details',CAST(:report AS jsonb),
                    'message',CAST(:message AS text),'occurredAt',clock_timestamp()))||jsonb_build_object('attempts',
                    COALESCE((replay_payload->>'attempts')::integer,0)+1),
                  modified_date=clock_timestamp(),update_by='system',version=COALESCE(version,0)+1
                WHERE company_id=:cid AND id=:id AND type='INV-BACKDATE' AND state='INIT'
                """), Map.of("cid", companyId, "id", id,
                "state", retry ? "INIT" : "ERROR", "status", retry ? 1 : 0,
                "message", "Phiếu đã ghi sổ; tính lại lịch sử chưa hoàn tất. " + detail,
                "trace", ExceptionUtils.getStackTrace(failure), "report", json(report)));
    }

    public void retry(RequestContext context, Long id) {
        TransactionTemplate admission = transaction();
        admission.setTimeout(RETRY_ADMISSION_TIMEOUT_SECONDS);
        admission.executeWithoutResult(status -> {
            // HTTP chỉ ghi nhận retry, không chờ khóa của worker hoặc tính lại lịch sử.
            // Giới hạn này riêng với admission; transaction replay nền vẫn giữ budget hiện hữu.
            jdbc.getJdbcTemplate().execute("SET LOCAL lock_timeout='1s'");
            jdbc.getJdbcTemplate().execute("SET LOCAL statement_timeout='3s'");
            int changed = jdbc.update(sql("""
                    UPDATE scm_inv_service.log_sync_data SET state='INIT',status=1,
                      modified_date=clock_timestamp(),update_by=:uid,version=COALESCE(version,0)+1
                    WHERE company_id=:cid AND id=:id AND type='INV-BACKDATE' AND state='ERROR'
                    """), Map.of("cid", context.getCompanyId(), "id", id, "uid", context.getRequester()));
            if (changed != 1) {
                throw new BusinessException(ValidationCode.inv_header_backdated_replay_retry_invalid);
            }
        });
    }

    public List<Map<String, Object>> list(Long companyId) {
        return jdbc.queryForList(sql("""
                SELECT id,code,state,start_date,end_date,message_error,replay_payload::text,
                       modified_date FROM scm_inv_service.log_sync_data
                WHERE company_id=:cid AND type='INV-BACKDATE' ORDER BY id DESC LIMIT 100
                """), Map.of("cid", companyId));
    }

    private boolean retryable(Throwable failure) {
        String sqlState = sqlState(failure);
        if (sqlState != null && Set.of("55P03", "40P01", "40001", "57014").contains(sqlState)) {
            return true;
        }
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof BusinessException business &&
                    (ValidationCode.item_validate_lock_timeout.getCode().equals(business.getCode())
                            || ValidationCode.wms_lock_validate_invalid_key.getCode().equals(business.getCode()))) {
                return true;
            }
            if (cause instanceof InventoryWorkspaceValidationException validation) {
                String report = json(validation.getReport());
                if (report.contains("COMPANY_VALUATION_BUSY") || report.contains("PLAN_STALE")) {
                    return true;
                }
            }
            if (cause.getClass().getSimpleName().contains("Lock") ||
                    cause.getClass().getSimpleName().contains("Timeout")) {
                return true;
            }
        }
        return false;
    }

    private String sqlState(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null) {
                return sql.getSQLState();
            }
        }
        return null;
    }

    private String sql(String statement) {
        if (!schema.matches("[a-zA-Z_][a-zA-Z0-9_]*")) {
            throw new IllegalStateException("Invalid Inventory schema");
        }
        return statement.replace("scm_inv_service.", schema + ".");
    }

    private TransactionTemplate transaction() {
        TransactionTemplate transaction = new TransactionTemplate(manager);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        transaction.setTimeout(30);
        return transaction;
    }

    private JsonNode read(String payload) {
        try {
            return mapper.readTree(payload);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Nội dung yêu cầu replay không hợp lệ", failure);
        }
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Không thể lưu kết quả tính lại lịch sử", failure);
        }
    }
}
