package com.xdp.scm_inv.sdk.dto.response;

public interface RefUsageProjection {

    String getSourceItemCode();

    String getSourceCode();

    Long getSourceTransId();

    String getSourceType();

    String getTargetCode();

    Long getTargetTransId();

    String getTargetType();

    String getTargetItemCode();

    String getUnit();

    Double getQuantity();

}
