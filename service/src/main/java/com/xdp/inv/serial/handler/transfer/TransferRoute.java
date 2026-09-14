package com.xdp.inv.serial.handler.transfer;

/** Khoa tuyen nguon/dich de doi chieu reservation khi duyet TRANSFER. */
record TransferRoute(
        Long transactionId,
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
