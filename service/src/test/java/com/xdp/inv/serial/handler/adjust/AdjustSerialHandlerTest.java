package com.xdp.inv.serial.handler.adjust;

import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.InvTransactionSerialRepo;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.SerialRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.BaseInboundSerialHandler;
import com.xdp.inv.serial.handler.BaseOutboundSerialHandler;
import com.xdp.inv.serial.support.SerialInventorySelectionSupport;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.inv.service.support.SequenceService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AdjustSerialHandlerTest {

    @Test
    void adjInDungVongDoiTangTon() {
        AdjustInSerialHandler handler = new AdjustInSerialHandler(
                mock(SerialTransactionSupport.class), mock(InvTransactionRepo.class),
                mock(SerialRepo.class), mock(InvTransactionSerialRepo.class),
                mock(SerialInventoryCustomRepo.class), mock(SerialReservationSupport.class),
                mock(SequenceService.class), mock(EntityManager.class),
                mock(com.xdp.inv.serial.support.SupplierSerialSupport.class));

        assertThat(handler).isInstanceOf(BaseInboundSerialHandler.class);
        assertThat(handler.operation()).isEqualTo(SerialOperation.ADJ_IN);
    }

    @Test
    void adjOutDungVongDoiGiamTon() {
        AdjustOutSerialHandler handler = new AdjustOutSerialHandler(
                mock(SerialInventorySelectionSupport.class),
                mock(SerialTransactionSupport.class), mock(SerialReservationSupport.class),
                mock(SerialInventoryRepo.class), mock(SerialInventoryCustomRepo.class));

        assertThat(handler).isInstanceOf(BaseOutboundSerialHandler.class);
        assertThat(handler.operation()).isEqualTo(SerialOperation.ADJ_OUT);
    }
}
