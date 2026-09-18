package com.xdp.inv.serial.support;

import com.xdp.inv.model.SerialTransaction;
import com.xdp.inv.repository.SerialTransactionRepo;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SerialReservationSupportTest {

    private static final RequestContext CONTEXT = RequestContext.of(137L, "test");

    @Mock SerialTransactionRepo transactionRepository;
    @Mock SerialInventoryCustomRepo customRepository;

    private SerialReservationSupport support;

    @BeforeEach
    void setUp() {
        support = new SerialReservationSupport(transactionRepository, customRepository);
    }

    @Test
    void reserveOutboundKhoaDoiChieuLaiRoiMoiGhiBatch() {
        List<SerialTransaction> reservations = List.of(reservation(1L), reservation(2L));
        when(customRepository.areOutboundReservationsAvailable(CONTEXT, reservations))
                .thenReturn(true);

        support.reserveOutbound(CONTEXT, reservations);

        verify(customRepository).lockSerialIds(CONTEXT, Set.of(1L, 2L));
        verify(customRepository).areOutboundReservationsAvailable(CONTEXT, reservations);
        verify(customRepository).insertSerialTransactions(CONTEXT, reservations);
    }

    @Test
    void reserveOutboundTuChoiNeuTonDoiSauKhiChon() {
        List<SerialTransaction> reservations = List.of(reservation(1L));
        when(customRepository.areOutboundReservationsAvailable(CONTEXT, reservations))
                .thenReturn(false);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> support.reserveOutbound(CONTEXT, reservations));

        assertEquals(ValidationCode.serial_validate_reservation_conflict.getCode(),
                exception.getCode());
        verify(customRepository, never()).insertSerialTransactions(CONTEXT, reservations);
    }

    @Test
    void reserveOutboundTuChoiSerialTrungTrongCungBatch() {
        List<SerialTransaction> reservations = List.of(reservation(1L), reservation(1L));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> support.reserveOutbound(CONTEXT, reservations));

        assertEquals(ValidationCode.serial_validate_reservation_conflict.getCode(),
                exception.getCode());
        verify(customRepository, never()).lockSerialIds(CONTEXT, Set.of(1L));
        verify(customRepository, never()).insertSerialTransactions(CONTEXT, reservations);
    }

    private SerialTransaction reservation(Long serialId) {
        return SerialTransaction.builder()
                .serialId(serialId)
                .itemId(10L)
                .lotId(20L)
                .siteId(30L)
                .warehouseId(40L)
                .locationId(50L)
                .state("DRAFT")
                .build();
    }
}
