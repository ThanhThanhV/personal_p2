package com.xdp.inv.model;

import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.Type;

import java.time.Instant;
import java.util.Map;

@Entity
@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Table(
        name = "log_sync_data",
        indexes = {
                @Index(name = "log_sync_data_idx_code", columnList = "companyId, code"),
                @Index(name = "log_sync_data_idx_type", columnList = "companyId, type"),
                @Index(name = "log_sync_data_idx_state", columnList = "companyId, state"),
                @Index(name = "log_sync_data_idx_status", columnList = "companyId, status"),
        }
)
@FieldDefaults(level = AccessLevel.PRIVATE)
// Logs: Dong bo du lieu
public class LogSyncData extends PersistableEntity<Long> {

    @Id
    // @IdSnowflake
    Long id;

    // Ma phieu header cua cac loai
    @Column(name = "code", length = 30, nullable = false)
    String code;

    // Loai
    @Column(name = "type", length = 15, nullable = false)
    String type;

    // Ngay bat dau
    @Column(name = "start_date", nullable = false, columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant startDate;

    // Ngay ket thuc
    @Column(name = "end_date", nullable = false, columnDefinition = "TIMESTAMP WITH TIME ZONE")
    Instant endDate;

    // Thoi gian dong bo
    @Column(name = "time_sync")
    Double timeSync;

    // Ten ham
    @Column(name = "method")
    String method;

    // Thong tin loi
    @Column(name = "message_error", columnDefinition = "TEXT")
    String messageError;

    // Thong tin loi cu the
    @Column(name = "stack_trace", columnDefinition = "TEXT")
    String stackTrace;

    String state;

    @Column(name = "replay_key", length = 100)
    String replayKey;

    @Type(JsonType.class)
    @Column(name = "replay_payload", columnDefinition = "jsonb")
    Map<String, Object> replayPayload;

    @PostPersist
    void markPersisted() {
        markNotNew();
    }

    @Override
    @PrePersist
    public void preCreate() {
        // Callback cha lấy ThreadLocal có thể rỗng/cũ ở async; giữ audit đã chụp từ request của log.
        ensureAuditFields();
        if (getStatus() == null) {
            setStatus(ApplicationConstants.STATUS_ACTIVE);
        }
    }

    public void ensureAuditFields() {
        if (getCreateDate() == null) {
            setCreateDate(startDate != null ? startDate : Instant.now());
        }
        if (getModifiedDate() == null) {
            setModifiedDate(endDate != null ? endDate : getCreateDate());
        }
        if (getCreateBy() == null || getCreateBy().isBlank()) {
            setCreateBy(getUpdateBy() == null || getUpdateBy().isBlank() ? "system" : getUpdateBy());
        }
        if (getUpdateBy() == null || getUpdateBy().isBlank()) {
            setUpdateBy(getCreateBy());
        }
    }

    public static LogSyncData of(
            RequestContext context,
            String code, String method,
            String type, String state
    ) {
        Instant now = Instant.now();
        Instant requestTime = context.getRequestTime() != null ? context.getRequestTime() : now;
        String requester = context.getRequester();
        if (requester == null || requester.isBlank()) {
            requester = "system";
        }

        return LogSyncData.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(code)
                .method(method)
                .type(type)
                .startDate(now)
                .state(state)
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createDate(requestTime)
                .modifiedDate(requestTime)
                .createBy(requester)
                .updateBy(requester)
                //.version(0L)
                .isNew(true)
                .build();
    }

}
