package com.xdp.inv.serial.handler.transfer;

import com.xdp.inv.model.LotTransaction;

/** Mot cap lot nguon/dich da doi chieu cua nghiep vu TRANSFER. */
public record TransferPair(LotTransaction source, LotTransaction target, int quantity) {
}
