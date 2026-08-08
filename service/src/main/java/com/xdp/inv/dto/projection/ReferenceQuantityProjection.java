package com.xdp.inv.dto.projection;

import java.math.BigDecimal;

public interface ReferenceQuantityProjection {

    Long getRefId();

    BigDecimal getQuantity();
}
