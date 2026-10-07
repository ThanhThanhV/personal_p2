package com.xdp.inv.repository.custom;

/** Anh chup nguon va dich de cap nhat mot serial inventory khi dieu chuyen. */
public record InventoryMove(
        Long id,
        Long serialId,
        Long itemId,
        Long sourceLotId,
        Long sourceSiteId,
        Long sourceWarehouseId,
        Long sourceLocationId,
        Long targetLotId,
        Long targetSiteId,
        Long targetWarehouseId,
        Long targetLocationId
) {
}
