package com.xdp.inv.serial.support;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import com.xdp.inv.model.Serial;
import com.xdp.inv.repository.custom.SerialInventoryCustomRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SupplierSerialSupportTest {

    @Mock SerialInventoryCustomRepo customRepository;
    @Mock SerialReservationSupport reservationSupport;

    @Test
    void claimTheoItemVaQuantityBangMotLanDocMotBatch() {
        RequestContext context = RequestContext.of(137L, "tester");
        Item item = Item.builder().id(10L).code("PHONE-01").serialRequired(true)
                .supplierSerialRequired(true).systemSerial(false).build();
        InvTransaction transaction = InvTransaction.builder().id(20L).invHeaderId(30L)
                .itemId(10L).code("GR-LINE-01").quantity(BigDecimal.valueOf(2)).build();
        List<Serial> pool = List.of(master(101L), master(102L));
        when(customRepository.findUnclaimedSupplierSerials(context, Map.of(10L, 2)))
                .thenReturn(pool);
        when(customRepository.claimSupplierSerials(eq(context), anyList())).thenReturn(2);

        new SupplierSerialSupport(customRepository, reservationSupport)
                .claimAvailable(context, List.of(transaction), Map.of(10L, item));

        verify(customRepository).findUnclaimedSupplierSerials(context, Map.of(10L, 2));
        ArgumentCaptor<List<Serial>> captor = ArgumentCaptor.forClass(List.class);
        verify(customRepository).claimSupplierSerials(eq(context), captor.capture());
        assertThat(captor.getValue()).allSatisfy(serial ->
                assertThat(serial.getSourceTransactionId()).isEqualTo(20L));
        verify(reservationSupport).reserve(eq(context), anyList());
    }

    @Test
    void poolSupplierThieuTraMaLoiRiengKhongNhanVoiPayloadImport() {
        RequestContext context = RequestContext.of(137L, "tester");
        Item item = Item.builder().id(10L).code("PHONE-01").serialRequired(true)
                .supplierSerialRequired(true).systemSerial(false).build();
        InvTransaction transaction = InvTransaction.builder().id(20L).invHeaderId(30L)
                .itemId(10L).quantity(BigDecimal.valueOf(5)).build();
        when(customRepository.findUnclaimedSupplierSerials(context, Map.of(10L, 5)))
                .thenReturn(List.of());

        BusinessException exception = assertThrows(BusinessException.class,
                () -> new SupplierSerialSupport(customRepository, reservationSupport)
                        .claimAvailable(context, List.of(transaction), Map.of(10L, item)));

        assertEquals(ValidationCode.serial_validate_receipt_supplier_pool_not_enough.getCode(),
                exception.getCode());
        verify(customRepository, org.mockito.Mockito.never())
                .claimSupplierSerials(eq(context), anyList());
    }

    private Serial master(Long id) {
        return Serial.builder().id(id).itemId(10L).serialCode("SUP-" + id)
                .sourceType("supplier").state("DRAFT").version(0L).build();
    }
}
