package com.xdp.inv.model;

import com.xdp.inv.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.scm_inv.sdk.dto.LogSyncDataDTO;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.hibernate.annotations.GenericGenerator;

import java.util.Date;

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
    @GenericGenerator(name = "id", strategy = "com.xdp.lib.generator.SnowflakeId")
    @GeneratedValue(generator = "id")
    @Column(name = "id")
    Long id;

    // Ma phieu header cua cac loai
    @Column(name = "code", length = 30, nullable = false)
    String code;

    // Loai
    @Column(name = "type", length = 15, nullable = false)
    String type;

    // Ngay bat dau
    @Column(name = "start_date", nullable = false)
    Date startDate;

    // Ngay ket thuc
    @Column(name = "end_date", nullable = false)
    Date endDate;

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

    public static LogSyncData of(
            RequestContext context,
            String code, String method,
            String type, String state
    ) {
        Date now = new Date();

        return LogSyncData.builder()
                .companyId(context.getCompanyId())
                .code(code)
                .method(method)
                .type(type)
                .startDate(now)
                .state(state)
                .status(ApplicationConstants.STATUS_ACTIVE)
                .createDate(context.getRequestTime())
                .modifiedDate(context.getRequestTime())
                .createBy(context.getRequester())
                .updateBy(context.getRequester())
                .build();
    }

}
