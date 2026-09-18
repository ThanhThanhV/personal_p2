package com.xdp.inv.serial.support;

import com.xdp.inv.repository.InvTransactionRepo;
import com.xdp.inv.repository.ItemRepo;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;

class SerialTransactionSupportTest {

    private SerialTransactionSupport support;

    @BeforeEach
    void setUp() {
        support = new SerialTransactionSupport(
                mock(InvTransactionRepo.class), mock(ItemRepo.class));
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
