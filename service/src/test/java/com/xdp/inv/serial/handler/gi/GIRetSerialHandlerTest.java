package com.xdp.inv.serial.handler.gi;

import static org.mockito.ArgumentMatchers.eq;

import static org.mockito.ArgumentMatchers.any;

import com.xdp.inv.serial.domain.SerialAction;
import com.xdp.inv.serial.domain.SerialOperation;
import com.xdp.inv.serial.handler.BaseOutboundSerialHandler;
import com.xdp.inv.serial.orchestration.SerialCommand;
import com.xdp.inv.repository.SerialInventoryRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.inv.serial.support.SerialInventorySelectionSupport;
import com.xdp.inv.serial.support.SerialReservationSupport;
import com.xdp.inv.serial.support.SerialTransactionSupport;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class GIRetSerialHandlerTest {

    @Test
    void keThuaDayDuVongDoiGiVaGiuOperationRieng() {
        SerialInventorySelectionSupport selectionSupport =
                mock(SerialInventorySelectionSupport.class);
        SerialTransactionSupport transactionSupport = mock(SerialTransactionSupport.class);
        SerialReservationSupport reservationSupport = mock(SerialReservationSupport.class);
        GIRetSerialHandler handler = new GIRetSerialHandler(
                selectionSupport, transactionSupport, reservationSupport,
                mock(SerialInventoryRepo.class), mock(SerialInventoryCustomRepo.class));
        RequestContext context = RequestContext.of(137L, "test");
        InvHeaderDTO header = new InvHeaderDTO();
        header.setId(100L);
        when(transactionSupport.loadTransactions(137L, 100L)).thenReturn(List.of());
        when(transactionSupport.loadItems(any(), eq(List.of()))).thenReturn(Map.of());
        when(selectionSupport.selectByTransactions(context, List.of(), Map.of()))
                .thenReturn(Map.of());
        when(reservationSupport.loadDrafts(137L, 100L)).thenReturn(List.of());
        when(selectionSupport.selectReservedByTransactions(
                context, List.of(), Map.of(), List.of(), List.of())).thenReturn(Map.of());

        handler.handle(command(context, header, SerialAction.CREATE));
        handler.handle(command(context, header, SerialAction.UPDATE));
        handler.handle(command(context, header, SerialAction.CANCEL));
        handler.handle(command(context, header, SerialAction.APPROVE));

        assertThat(handler).isInstanceOf(BaseOutboundSerialHandler.class);
        assertThat(handler.operation()).isEqualTo(SerialOperation.GI_RET);
        verify(transactionSupport, org.mockito.Mockito.times(3))
                .loadTransactions(137L, 100L);
        verify(reservationSupport, org.mockito.Mockito.times(3)).release(context, 100L);
    }

    private SerialCommand command(
            RequestContext context,
            InvHeaderDTO header,
            SerialAction action
    ) {
        return new SerialCommand(context, header, SerialOperation.GI_RET, action);
    }
}
