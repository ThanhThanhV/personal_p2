package com.xdp.inv.wms.operation.dto;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Data
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "WMS Warehouse Execution Task (Put-away, Picking, Transfer)")
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WmsTaskDTO extends XDPBaseDTO {

    @Schema(description = "Task ID", example = "1002300099")
    Long id;

    @Schema(description = "Company ID", example = "1")
    Long companyId;

    @Schema(description = "Task code, uppercase ASCII letters/digits or - _ ., max 50 characters; immutable after creation",
            example = "TSK-PUT-2026-0001", maxLength = 50)
    String code;

    @Schema(description = "Task type (PUT_AWAY, PICKING, TRANSFER)", example = "PUT_AWAY")
    String taskType;

    @Schema(description = "ID bộ phận chịu trách nhiệm thực hiện tác vụ", example = "10001")
    Long orgId;

    @Schema(description = "Username of the operator assigned to this task", example = "john_wms")
    String operatorId;

    @Schema(description = "Task state (NEW, IN_PROGRESS, COMPLETED, CANCELLED)", example = "NEW")
    String state;

    @Schema(description = "Mô tả hoặc hướng dẫn thực hiện tác vụ")
    String description;

    @Schema(description = "Creator username", example = "system")
    String createBy;

    @Schema(description = "Creation timestamp")
    Instant createDate;

    @Schema(description = "Last update username", example = "system")
    String updateBy;

    @Schema(description = "Last modification timestamp")
    Instant modifiedDate;

    @Schema(description = "List of task detail lines")
    List<WmsTaskLineDTO> lines;

    @Builder.Default
    @Schema(description = "Cấu hình workflow dạng Map")
    Map<String, Object> workflowConfig = new HashMap<>();

    public void buildConfigWorkflow() {
        if (workflowConfig == null) {
            workflowConfig = new HashMap<>();
        }
        workflowConfig.put("refApp", "scm-inv-service");
        workflowConfig.put("refEntity", "wms_task");
        workflowConfig.put("refType", taskType);
        workflowConfig.put("refId", getId());
    }
}
