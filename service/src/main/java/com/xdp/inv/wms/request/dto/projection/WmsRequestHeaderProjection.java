package com.xdp.inv.wms.request.dto.projection;

import com.xdp.inv.wms.request.dto.WmsRequestHeaderDTO;

import java.time.Instant;

public interface WmsRequestHeaderProjection {

    Long getId();

    Long getCompanyId();

    String getCode();

    String getType();

    String getMode();

    String getState();

    Long getCateRequestId();

    Long getOrgId();

    String getSupplier();

    Instant getExpectedDate();

    String getDescription();

    Integer getStatus();

    String getCreateBy();

    Instant getCreateDate();

    String getUpdateBy();

    Instant getModifiedDate();

    default WmsRequestHeaderDTO toDTO() {
        WmsRequestHeaderDTO dto = WmsRequestHeaderDTO.builder()
                .id(getId())
                .companyId(getCompanyId())
                .code(getCode())
                .type(getType())
                .mode(getMode())
                .state(getState())
                .cateRequestId(getCateRequestId())
                .orgId(getOrgId())
                .supplier(getSupplier())
                .expectedDate(getExpectedDate())
                .description(getDescription())
                .status(getStatus())
                .createBy(getCreateBy())
                .createDate(getCreateDate())
                .updateBy(getUpdateBy())
                .modifiedDate(getModifiedDate())
                .build();
        dto.buildConfigWorkflow();
        return dto;
    }
}
