package com.xdp.inv.serial.application;

import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;

public record SerialCommand(
        RequestContext context,
        InvHeaderDTO header,
        SerialOperation operation,
        SerialAction action
) {
}
