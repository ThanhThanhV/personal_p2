package com.xdp.scm_inv.sdk.dto.response;

import java.math.BigDecimal;

public interface RefUsageProjection {

    String getSourceItemCode();

    String getSourceCode();

    Long getSourceTransId();

    String getSourceType();

    String getTargetCode();

    Long getTargetTransId();

    String getTargetType();

    String getTargetItemCode();

    Long getTargetItemId();

    String getUnit();

    BigDecimal getQuantity();

}
