package com.xdp.inv.serial.orchestration;

import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;

/**
 * Anh chup toi thieu de dispatcher chuyen mot action den handler.
 *
 * <p>Header duoc giu nguyen trong command de operation, transaction va transType
 * luon cung mot chung tu, tranh truyen nhieu tham so roi ghep nham.</p>
 *
 * @param context ngu canh company va user cua request
 * @param header header dang xu ly
 * @param operation strategy duoc chon tu transaction/transType
 * @param action buoc lifecycle can thuc thi
 */
public record SerialCommand(
        RequestContext context,
        InvHeaderDTO header,
        SerialOperation operation,
        SerialAction action
) {
}
