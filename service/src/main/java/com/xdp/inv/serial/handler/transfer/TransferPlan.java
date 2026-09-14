package com.xdp.inv.serial.handler.transfer;

import java.util.List;

/** Ke hoach dieu chuyen serial gom tat ca cap lot cua mot header. */
public record TransferPlan(List<TransferPair> pairs) {
}
