package com.xdp.inv.dto.projection;

import java.math.BigDecimal;

/** Snapshot tồn vật lý để kiểm tra Picking theo batch, không giữ entity JPA trong vòng claim. */
public record PickingLocationStock(
        Long siteId,

        Long warehouseId,

        Long locationId,

        Long itemId,

        Long lotId,

        BigDecimal onHand) {
}
