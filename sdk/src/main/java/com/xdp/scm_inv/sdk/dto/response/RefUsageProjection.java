package com.xdp.scm_inv.sdk.dto.response;

public interface RefUsageProjection {

    Long getSourceItemCode();

    String getSourceCode();

    Long getSourceTransId();

    String getSourceType();

    String getTargetCode();

    Long getTargetTransId();

    String getTargetType();

    Long getTargetItemCode();

    String getUnit();

    Double getQuantity();

}
