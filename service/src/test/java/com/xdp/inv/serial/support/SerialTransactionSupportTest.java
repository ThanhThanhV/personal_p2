package com.xdp.inv.serial.support;

import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SerialTransactionSupportTest {

    @Test
    void loadsDistinctItemIdsAtMdWithAuthenticatedCaller() {
        RequestContext context = RequestContext.of(137L, "serial-user");
        MdInventoryCatalog catalog = mock(MdInventoryCatalog.class);
        SerialTransactionSupport source = new SerialTransactionSupport(mock(InvTransactionRepo.class), catalog);
        ItemDTO item = ItemDTO.builder().id(20L).serialRequired(true).serialSupplierRequired(true).build();
        when(catalog.itemsByIds(context, Set.of(20L))).thenReturn(Map.of(20L, item));

        Map<Long, ItemDTO> result = source.loadItems(context, List.of(
                InvTransaction.builder().id(1L).itemId(20L).build(),
                InvTransaction.builder().id(2L).itemId(20L).build()));

        assertThat(result).containsEntry(20L, item);
        verify(catalog).itemsByIds(context, Set.of(20L));
    }

    private SerialTransactionSupport support;

    @BeforeEach
    void setUp() {
        support = new SerialTransactionSupport(
                mock(InvTransactionRepo.class), mock(MdInventoryCatalog.class));
    }

    @Test
    void serialQuantityAcceptsWholeValuesRegardlessOfDecimalScale() {
        assertThat(support.requireQuantity(new BigDecimal("1"))).isEqualTo(1);
        assertThat(support.requireQuantity(new BigDecimal("2.000"))).isEqualTo(2);
        assertThat(SerialTransactionSupport.requireWholeQuantity(
                new BigDecimal("3.0"))).isEqualTo(3);
    }

    @Test
    void serialQuantityRejectsFractionalValuesWithoutRounding() {
        assertCode(
                () -> support.requireQuantity(new BigDecimal("1.5")),
                ValidationCode.serial_validate_invalid_quantity_integer);
        assertCode(
                () -> SerialTransactionSupport.requireWholeQuantity(
                        new BigDecimal("2.25")),
                ValidationCode.serial_validate_invalid_quantity_integer);
    }

    @Test
    void serialQuantityRejectsMissingZeroAndNegativeValues() {
        assertCode(
                () -> support.requireQuantity(null),
                ValidationCode.serial_validate_required_quantity);
        assertCode(
                () -> support.requireQuantity(BigDecimal.ZERO),
                ValidationCode.serial_validate_invalid_quantity_positive);
        assertCode(
                () -> support.requireQuantity(new BigDecimal("-1")),
                ValidationCode.serial_validate_invalid_quantity_positive);
    }

    private void assertCode(Runnable action, ValidationCode expected) {
        BusinessException exception = assertThrows(BusinessException.class, action::run);
        assertEquals(expected.getCode(), exception.getCode());
    }
}
