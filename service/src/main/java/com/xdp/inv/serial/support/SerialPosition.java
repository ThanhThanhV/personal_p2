package com.xdp.inv.serial.support;

/** Khoa vi tri ton de gom va doi chieu serial trong bo nho. */
record SerialPosition(
        Long itemId,
        Long lotId,
        Long siteId,
        Long warehouseId,
        Long locationId
) {
}
