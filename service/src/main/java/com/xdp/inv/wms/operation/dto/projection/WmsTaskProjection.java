package com.xdp.inv.wms.operation.dto.projection;

import com.xdp.inv.wms.operation.dto.WmsTaskDTO;

import java.time.Instant;
import java.util.Collections;

public interface WmsTaskProjection {

    Long getId();

    Long getCompanyId();

    String getCode();

    String getTaskType();

    Long getOrgId();

    String getOperatorId();

    String getState();

    String getDescription();

    Integer getStatus();

    String getCreateBy();

    Instant getCreateDate();

    String getUpdateBy();

    Instant getModifiedDate();

    default WmsTaskDTO toDTO() {
        WmsTaskDTO dto = WmsTaskDTO.builder()
                .id(getId())
                .companyId(getCompanyId())
                .code(getCode())
                .taskType(getTaskType())
                .orgId(getOrgId())
                .operatorId(getOperatorId())
                .state(getState())
                .description(getDescription())
                .status(getStatus())
                .createBy(getCreateBy())
                .createDate(getCreateDate())
                .updateBy(getUpdateBy())
                .modifiedDate(getModifiedDate())
                .lines(Collections.emptyList())
                .build();
        dto.buildConfigWorkflow();
        return dto;
    }
}
