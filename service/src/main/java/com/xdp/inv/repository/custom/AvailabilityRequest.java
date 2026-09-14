package com.xdp.inv.repository.custom;

/** Nhu cau doc serial ton theo mot vi tri va so luong can cap phat. */
public record AvailabilityRequest(
        Long itemId,
        Long lotId,
        Long siteId,
        Long warehouseId,
        Long locationId,
        int quantity
) {
}
