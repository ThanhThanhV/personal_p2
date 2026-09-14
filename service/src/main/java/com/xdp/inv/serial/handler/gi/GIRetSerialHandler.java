package com.xdp.inv.serial.handler.gi;

import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.BaseOutboundSerialHandler;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialInventorySelectionSupport;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import org.springframework.stereotype.Component;

/**
 * Handler cho transType GI-RET, ke thua tron ven vong doi serial cua transaction GI.
 * Chi override action khi nghiep vu tra nha cung cap co quy tac khac GI thong thuong.
 */
@Component
public class GIRetSerialHandler extends BaseOutboundSerialHandler {

    public GIRetSerialHandler(
            SerialInventorySelectionSupport selectionSupport,
            SerialTransactionSupport transactionSupport,
            SerialReservationSupport reservationSupport,
            SerialInventoryRepo serialInventoryRepository,
            SerialInventoryCustomRepo serialInventoryCustomRepository
    ) {
        super(selectionSupport, transactionSupport, reservationSupport,
                serialInventoryRepository, serialInventoryCustomRepository);
    }

    @Override
    public SerialOperation operation() {
        return SerialOperation.GI_RET;
    }
}
