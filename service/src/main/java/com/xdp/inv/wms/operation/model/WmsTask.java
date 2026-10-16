package com.xdp.inv.wms.operation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.inv.wms.validation.WmsDocumentCodeValidator;
import com.xdp.lib.annotation.IdSnowflake;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.CodeValidator;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import com.xdp.inv.wms.operation.dto.WmsTaskLineDTO;
import java.time.Instant;
import java.util.List;

/**
 * Bảng đầu tác vụ vận hành kho.
 *
 * <p>Đại diện một công việc vật lý được giao cho nhân viên kho như cất hàng,
 * lấy hàng hoặc điều chuyển vị trí; theo dõi người thực hiện và trạng thái task.</p>
 */
@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "wms_task", indexes = {
        @Index(name = "idx_wms_tsk_company", columnList = "companyId"),
        @Index(name = "idx_wms_tsk_code", columnList = "companyId, code")
})
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTask extends PersistableEntity<Long> {

    @Id
    Long id;

    @Column(nullable = false, length = 50, unique = true)
    String code;

    @Column(nullable = false, length = 20)
    String taskType; // PUT_AWAY, PICKING, TRANSFER

    /**
     * Bộ phận chịu trách nhiệm thực hiện tác vụ.
     *
     * <p>Để nullable nhằm tương thích các task đã phát sinh trước khi bổ sung org.</p>
     */
    Long orgId;

    @Column(length = 50)
    String operatorId;

    @Column(nullable = false, length = 20)
    String state; // NEW, IN_PROGRESS, COMPLETED, CANCELLED

    @Column(columnDefinition = "TEXT")
    String description;

    @PostPersist
    void markPersisted() {
        markNotNew();
    }

    public static WmsTask of(RequestContext context, WmsTaskDTO dto) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        Long id = SnowflakeId.getInstance().nextId();
        String taskType = dto.getTaskType() != null ? dto.getTaskType() : ApplicationConstants.WmsTaskType.PUT_AWAY.getCode();
        String taskCode = dto.getCode();
        if (StringUtils.isBlank(taskCode)) {
            taskCode = "TSK-" + taskType + "-" + id;
        }

        return WmsTask.builder()
                .id(id)
                .companyId(context.getCompanyId())
                .code(WmsDocumentCodeValidator.normalize(taskCode))
                .taskType(taskType)
                .orgId(dto.getOrgId())
                .operatorId(dto.getOperatorId())
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .description(dto.getDescription())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                //.version(0L)
                .isNew(true)
                .build();
    }

    public static WmsTask of(RequestContext context, String taskCode, ApplicationConstants.WmsTaskType taskType) {
        return of(context, taskCode, taskType, null);
    }

    /** Sinh ma task hop le tu nguon; ma tham chieu nguon tren dong van giu nguyen. */
    public static String generateCodeFromSource(
            ApplicationConstants.WmsTaskType taskType,
            String sourceCode,
            long sourceId,
            boolean retry
    ) {
        String baseCode = taskType.getPrefix() + CodeValidator.normalizeCode(sourceCode);

        // Nguon cu co ky tu sai hoac ma dai khong duoc lam hong ma task moi.
        // Dung ID nguon de tranh trung ma do xoa ky tu hoac cat ma nguon.
        if (!CodeValidator.isValidCode(sourceCode)
                || baseCode.length() > WmsDocumentCodeValidator.MAX_CODE_LENGTH) {
            baseCode = taskType.getPrefix() + sourceId;
        }

        if (retry) {
            String suffix = "-R" + SnowflakeId.getInstance().nextId();
            int maxBaseLength = WmsDocumentCodeValidator.MAX_CODE_LENGTH - suffix.length();
            baseCode = baseCode.substring(0, Math.min(baseCode.length(), maxBaseLength)) + suffix;
        }

        return WmsDocumentCodeValidator.normalize(baseCode);
    }

    /**
     * Tạo task tự động từ chứng từ kho và giữ lại mô tả nguồn để người vận hành đọc.
     */
    public static WmsTask of(
            RequestContext context,
            String taskCode,
            ApplicationConstants.WmsTaskType taskType,
            String description
    ) {
        return of(context, taskCode, taskType, null, description);
    }

    /**
     * Tạo task tự động và mang theo bộ phận từ yêu cầu WMS nguồn nếu có.
     */
    public static WmsTask of(
            RequestContext context,
            String taskCode,
            ApplicationConstants.WmsTaskType taskType,
            Long orgId,
            String description
    ) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";
        Long id = SnowflakeId.getInstance().nextId();

        return WmsTask.builder()
                .id(id)
                .companyId(context.getCompanyId())
                .code(WmsDocumentCodeValidator.normalize(taskCode))
                .taskType(taskType.getCode())
                .orgId(orgId)
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .description(description)
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                //.version(0L)
                .isNew(true)
                .build();
    }

    /** Tạo task tham chiếu chỉ dùng để ghi lịch sử movement, không lưu xuống bảng task. */
    public static WmsTask movementReference(Long companyId, String code) {
        return WmsTask.builder()
                .id(0L)
                .companyId(companyId)
                .code(code)
                .taskType(ApplicationConstants.WmsTaskType.PICKING.getCode())
                .build();
    }

    public void updateFromDTO(RequestContext context, WmsTaskDTO dto) {
        if (dto == null) return;
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String updater = context.getRequester() != null ? context.getRequester() : "system";

        if (dto.getTaskType() != null) this.taskType = dto.getTaskType();
        if (dto.getOrgId() != null) this.orgId = dto.getOrgId();
        if (dto.getOperatorId() != null) this.operatorId = dto.getOperatorId();
        if (dto.getState() != null) this.state = dto.getState();
        if (dto.getDescription() != null) this.description = dto.getDescription();
        if (dto.getStatus() != null) this.setStatus(dto.getStatus());
        this.setUpdateBy(updater);
        this.setModifiedDate(now);
    }

    public WmsTaskDTO toDTO(List<WmsTaskLineDTO> details) {
        WmsTaskDTO dto = WmsTaskDTO.builder()
                .id(this.getId())
                .companyId(this.getCompanyId())
                .code(this.getCode())
                .taskType(this.getTaskType())
                .orgId(this.getOrgId())
                .operatorId(this.getOperatorId())
                .state(this.getState())
                .description(this.getDescription())
                .status(this.getStatus())
                .createBy(this.getCreateBy())
                .createDate(this.getCreateDate())
                .updateBy(this.getUpdateBy())
                .modifiedDate(this.getModifiedDate())
                .lines(details)
                .build();
        dto.buildConfigWorkflow();
        return dto;
    }
}
