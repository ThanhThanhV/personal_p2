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
 * Đầu công việc vận hành kho, lưu tại bảng {@code wms_task}.
 *
 * <p>Thuộc tầng Warehouse Logistics; {@link WmsTaskLine} giữ kế hoạch hàng, lô,
 * vị trí và số lượng. Task được tạo thủ công hoặc sinh từ chứng từ/yêu cầu theo
 * cấu hình, sau đó giao người, gửi duyệt và thực hiện.</p>
 *
 * <ul>
 *     <li>PUT_AWAY tham chiếu GR đã ghi sổ; thực hiện mới tăng tồn vị trí.</li>
 *     <li>PICKING từ REQ-GI đã giữ tồn có thể xảy ra trước GI; lượng thực lấy
 *     phải có {@link WmsPickingExecution} để GI tham chiếu.</li>
 *     <li>TRANSFER tham chiếu chứng từ điều chuyển đã release; task di chuyển
 *     tồn vị trí, ledger đủ điều kiện mới cho Core ghi sổ tồn chính thức.</li>
 * </ul>
 *
 * <p>{@code status} kế thừa theo workflow, {@code state} theo tiến độ thực hiện.
 * COMPLETED chỉ có nghĩa task đã xong, không tự động đồng nghĩa GI đã xuất hay
 * TRANSFER đã ghi sổ. Duyệt Picking Web đầy đủ kế hoạch có thể tự execute trong
 * callback; không được chỉ dựa vào status APPROVED để kết luận đã có execution.</p>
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

    /** Mã chữ hoa hợp lệ; mã task và mã chứng từ nguồn là hai định danh riêng. */
    @Column(nullable = false, length = 50, unique = true)
    String code;

    /** Mã WmsTaskType, xác định handler và ý nghĩa tham chiếu của các dòng. */
    @Column(nullable = false, length = 20)
    String taskType;

    /**
     * Bộ phận chịu trách nhiệm, có thể kế thừa từ yêu cầu nguồn.
     *
     * <p>Nullable để tương thích task cũ chưa có thông tin bộ phận.</p>
     */
    Long orgId;

    /** Định danh người được giao việc; thao tác assign không tự thực hiện task. */
    @Column(length = 50)
    String operatorId;

    /** NEW, IN_PROGRESS, COMPLETED hoặc CANCELLED; tách khỏi trạng thái workflow. */
    @Column(nullable = false, length = 20)
    String state;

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

    /** Sinh mã task hợp lệ từ nguồn; mã tham chiếu nguồn trên dòng vẫn giữ nguyên. */
    public static String generateCodeFromSource(
            ApplicationConstants.WmsTaskType taskType,
            String sourceCode,
            long sourceId,
            boolean retry
    ) {
        String baseCode = taskType.getPrefix() + CodeValidator.normalizeCode(sourceCode);

        // Nguồn cũ có ký tự sai hoặc mã dài không được làm hỏng mã task mới.
        // Dùng ID nguồn để tránh trùng mã do xóa ký tự hoặc cắt mã nguồn.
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
     * Tạo task tự động từ chứng từ kho và giữ mô tả nguồn để người vận hành đọc.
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

    /** Task tạm chỉ để ghi lịch sử dispatch/hoàn hàng; không lưu row có id=0 này. */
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
