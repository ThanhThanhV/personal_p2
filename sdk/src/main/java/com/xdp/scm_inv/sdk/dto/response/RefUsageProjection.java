package com.xdp.scm_inv.sdk.dto.response;

public interface RefUsageProjection {

    Long getSourceItemId();

    String getSourceCode();

    Long getSourceTransId();

    String getSourceType();

    String getTargetCode();

    Long getTargetTransId();

    String getTargetType();

    Long getTargetItemId();

    String getUnit();

    Double getQuantity();

}
