package com.xdp.inv.dto;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

class InvTransactionPrecisionTest {

    @Test
    void calculatesTotalAmountWithoutRoundingQuantity() {
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .quantity(new BigDecimal("0.158"))
                .unitCost(new BigDecimal("1860000"))
                .build();

        BigDecimal totalAmount = InvTransactionDTO.getTotalAmount("GR", transaction);

        assertThat(totalAmount).isEqualByComparingTo("293880");
        assertThat(transaction.getQuantity()).isEqualByComparingTo("0.158");
    }

    @Test
    void calculatesDisplayedCaseWithoutRoundingAmount() {
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .quantity(new BigDecimal("0.16"))
                .unitCost(new BigDecimal("1860000"))
                .build();

        BigDecimal totalAmount = InvTransactionDTO.getTotalAmount("GR", transaction);

        assertThat(totalAmount).isEqualByComparingTo("297600");
    }
}
