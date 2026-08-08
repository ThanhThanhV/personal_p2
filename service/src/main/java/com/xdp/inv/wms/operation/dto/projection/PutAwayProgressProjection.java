package com.xdp.inv.wms.operation.dto.projection;

import java.math.BigDecimal;

public interface PutAwayProgressProjection {

    Long getRefId();

    BigDecimal getPlannedQuantity();

    BigDecimal getExecutedQuantity();
}
