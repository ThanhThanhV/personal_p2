package com.xdp.inv.serial.handler.transfer;

import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialInventorySelectionSupport;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class TransferSerialHandlerTest {

    @Test
    void khaiBaoDayDuVongDoiDieuChuyen() {
        TransferSerialHandler handler = new TransferSerialHandler(
                mock(TransferSerialPlanner.class), mock(SerialInventorySelectionSupport.class),
                mock(SerialTransactionSupport.class), mock(SerialReservationSupport.class),
                mock(InvTransactionSerialRepo.class), mock(SerialInventoryRepo.class),
                mock(SerialInventoryCustomRepo.class), mock(EntityManager.class));

        assertThat(handler.operation()).isEqualTo(SerialOperation.TRANSFER);
        assertThat(handler.supportedActions()).containsExactlyInAnyOrder(SerialAction.values());
    }
}
