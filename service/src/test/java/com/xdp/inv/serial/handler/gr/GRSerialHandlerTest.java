package com.xdp.inv.serial.handler.gr;

import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialCodeGenerationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class GRSerialHandlerTest {

    @Test
    void khaiBaoDayDuVongDoiNhapKho() {
        GRSerialHandler handler = new GRSerialHandler(
                mock(SerialTransactionSupport.class), mock(InvTransactionRepo.class),
                mock(SerialRepo.class), mock(SerialTransactionRepo.class),
                mock(SerialInventoryCustomRepo.class), mock(SerialReservationSupport.class),
                mock(SerialCodeGenerationSupport.class), mock(EntityManager.class),
                mock(com.xdp.inv.serial.support.SupplierSerialSupport.class));

        assertThat(handler.operation()).isEqualTo(SerialOperation.GR);
        assertThat(handler.supportedActions()).containsExactlyInAnyOrder(SerialAction.values());
    }
}
