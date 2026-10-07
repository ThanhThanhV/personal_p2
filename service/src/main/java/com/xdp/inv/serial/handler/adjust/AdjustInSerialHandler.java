package com.xdp.inv.serial.handler.adjust;

import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.BaseInboundSerialHandler;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialCodeGenerationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.inv.serial.support.SupplierSerialSupport;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

/**
 * Handler ADJ-IN dung vong doi tang ton chung cua serial.
 *
 * <p>Vi du InvHeader type=AUDIT thua 2 san pham: transaction van la ADJ-IN.
 * Item system tao 2 ma tu MD; item supplier giu dung 2 master da import. Khi
 * duyet, handler tao 2 inventory nhu mot lan tang ton binh thuong.</p>
 */
@Component
public class AdjustInSerialHandler extends BaseInboundSerialHandler {

    public AdjustInSerialHandler(
            SerialTransactionSupport transactionSupport,
            InvTransactionRepo transactionRepository,
            SerialRepo serialRepository,
            SerialTransactionRepo serialTransactionRepository,
            SerialInventoryCustomRepo serialInventoryCustomRepository,
            SerialReservationSupport reservationSupport,
            SerialCodeGenerationSupport codeGenerationSupport,
            EntityManager entityManager,
            SupplierSerialSupport supplierSerialSupport
    ) {
        super(transactionSupport, transactionRepository, serialRepository,
                serialTransactionRepository, serialInventoryCustomRepository,
                reservationSupport, codeGenerationSupport, entityManager, supplierSerialSupport);
    }

    @Override
    public SerialOperation operation() {
        return SerialOperation.ADJ_IN;
    }
}
