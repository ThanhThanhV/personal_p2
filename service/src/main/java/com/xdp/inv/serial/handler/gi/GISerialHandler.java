package com.xdp.inv.serial.handler.gi;

import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.BaseOutboundSerialHandler;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialInventorySelectionSupport;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import org.springframework.stereotype.Component;

/** Handler GI: tach dieu huong lifecycle khoi reservation, approve va reversal. */
@Component
public class GISerialHandler extends BaseOutboundSerialHandler {

    public GISerialHandler(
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
        return SerialOperation.GI;
    }

}
