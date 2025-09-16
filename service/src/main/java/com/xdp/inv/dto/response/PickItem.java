package com.xdp.inv.dto.response;

import java.util.Date;

public interface PickItem {

    Long getLotId();
    String getLotCode();
    Double getQuantity();
    Double getPick();
    String getUnit();
    Double getUnitCost();
    Date getExpiredDate();
}
