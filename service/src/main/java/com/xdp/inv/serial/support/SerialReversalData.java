package com.xdp.inv.serial.support;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.SerialInventory;
import com.xdp.inv.model.SerialTransaction;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Anh chup du lieu da doi chieu de dao document GR hoac GI theo batch. */
public record SerialReversalData(
        Map<Long, InvHeaderDTO> cancelHeaderById,
        Map<Long, Long> sourceHeaderIdByCancelHeader,
        Map<Long, List<SerialTransaction>> historiesByHeader,
        Map<Long, Map<Long, InvTransaction>> cancelTransactionsByHeader,
        Map<Long, SerialInventory> inventoryBySerialId,
        Set<Long> serialIds
) {
    public boolean isEmpty() {
        return serialIds.isEmpty();
    }
}
