package com.xdp.inv.serial.handler.adjust;

import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.BaseOutboundSerialHandler;
import com.xdp.inv.serial.support.SerialInventorySelectionSupport;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import org.springframework.stereotype.Component;

/**
 * Handler ADJ-OUT dung vong doi giam ton chung cua serial.
 *
 * <p>Vi du InvHeader type=AUDIT thieu SN001 va SN002: transaction van la
 * ADJ-OUT. Neu payload gui hai ma nay, handler giu dung hai inventory khi tao
 * phieu va xoa dung hai inventory khi duyet.</p>
 */
@Component
public class AdjustOutSerialHandler extends BaseOutboundSerialHandler {

    public AdjustOutSerialHandler(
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
        return SerialOperation.ADJ_OUT;
    }
}
