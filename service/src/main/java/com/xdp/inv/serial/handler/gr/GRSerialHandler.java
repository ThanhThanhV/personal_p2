package com.xdp.inv.serial.handler.gr;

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

/** Handler GR su dung vong doi tang ton chung cua serial. */
@Component
public class GRSerialHandler extends BaseInboundSerialHandler {

    public GRSerialHandler(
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
        return SerialOperation.GR;
    }
}
