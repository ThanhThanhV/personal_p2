package com.xdp.inv.serial.handler.adjust;

import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.BaseInboundSerialHandler;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.inv.serial.support.SupplierSerialSupport;
import com.xdp.inv.service.support.SequenceService;
import jakarta.persistence.EntityManager;
import org.springframework.stereotype.Component;

/**
 * Handler ADJ-IN dung vong doi tang ton chung cua serial.
 *
 * <p>Vi du kiem ke AUDIT thua 2 san pham: transaction van la ADJ-IN, handler
 * tao 2 slot DRAFT va khi duyet tao 2 inventory nhu mot lan tang ton.</p>
 */
@Component
public class AdjustInSerialHandler extends BaseInboundSerialHandler {

    public AdjustInSerialHandler(
            SerialTransactionSupport transactionSupport,
            InvTransactionRepo transactionRepository,
            SerialRepo serialRepository,
            InvTransactionSerialRepo transactionSerialRepository,
            SerialInventoryCustomRepo serialInventoryCustomRepository,
            SerialReservationSupport reservationSupport,
            SequenceService sequenceService,
            EntityManager entityManager,
            SupplierSerialSupport supplierSerialSupport
    ) {
        super(transactionSupport, transactionRepository, serialRepository,
                transactionSerialRepository, serialInventoryCustomRepository,
                reservationSupport, sequenceService, entityManager, supplierSerialSupport);
    }

    @Override
    public SerialOperation operation() {
        return SerialOperation.ADJ_IN;
    }
}
