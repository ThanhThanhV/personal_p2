package com.xdp.inv.wms.operation.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.wms.operation.dto.WmsTaskDTO;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.models.PersistableEntity;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import jakarta.persistence.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Entity
@Getter
@Setter
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@EqualsAndHashCode(callSuper = false)
@Table(name = "wms_task", indexes = {
        @Index(name = "idx_wms_tsk_company", columnList = "companyId"),
        @Index(name = "idx_wms_tsk_code", columnList = "companyId, code"),
        @Index(name = "idx_wms_tsk_ref", columnList = "companyId, refType, refCode")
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

    @Column(length = 20)
    String refType; // GR, GI, TRN, REQ-GR, REQ-GI, etc.

    @Column(length = 50)
    String refCode;

    Long siteId;

    Long warehouseId;

    @Column(length = 50)
    String operatorId;

    @Column(nullable = false, length = 20)
    String state; // NEW, IN_PROGRESS, COMPLETED, CANCELLED

    @Column(columnDefinition = "TEXT")
    String description;

    public static WmsTask of(RequestContext context, WmsTaskDTO dto, Long computedSiteId, Long computedWarehouseId) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        String taskType = dto.getTaskType() != null ? dto.getTaskType() : ApplicationConstants.WmsTaskType.PUT_AWAY.getCode();
        String refType = dto.getRefType() != null ? dto.getRefType() : ApplicationConstants.WmsRefType.GR.getCode();
        String refCode = dto.getRefCode();

        String taskCode = dto.getCode();
        if (StringUtils.isBlank(taskCode)) {
            taskCode = "TSK-" + taskType + "-" + SnowflakeId.getInstance().nextId();
        }

        Long whId = computedWarehouseId != null ? computedWarehouseId : dto.getWarehouseId();
        Long sId = computedSiteId;

        return WmsTask.builder()
                .id(dto.getId() != null ? dto.getId() : SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(taskCode)
                .taskType(taskType)
                .refType(refType)
                .refCode(refCode)
                .siteId(sId)
                .warehouseId(whId)
                .operatorId(dto.getOperatorId())
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();
    }

    public static WmsTask of(RequestContext context, String taskCode, ApplicationConstants.WmsTaskType taskType,
                             ApplicationConstants.WmsRefType refType, String refCode, Long siteId, Long warehouseId) {
        Instant now = context.getRequestTime() != null ? context.getRequestTime() : Instant.now();
        String creator = context.getRequester() != null ? context.getRequester() : "system";

        return WmsTask.builder()
                .id(SnowflakeId.getInstance().nextId())
                .companyId(context.getCompanyId())
                .code(taskCode)
                .taskType(taskType.getCode())
                .refType(refType.getCode())
                .refCode(refCode)
                .siteId(siteId)
                .warehouseId(warehouseId)
                .state(ApplicationConstants.WmsTaskState.NEW.getCode())
                .status(ApplicationConstants.STATUS_NEW)
                .createBy(creator)
                .updateBy(creator)
                .createDate(now)
                .modifiedDate(now)
                .version(0L)
                .build();
    }
}
