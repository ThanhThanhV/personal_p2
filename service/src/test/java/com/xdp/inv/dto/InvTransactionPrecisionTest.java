package com.xdp.inv.dto;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.lib.dto.RequestContext;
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

    @Test
    void createSnapshotsPricingMethodFromResolvedItemPolicy() {
        InvTransactionDTO input = InvTransactionDTO.builder()
                .itemId(10L)
                .pricingMethod("FIFO")
                .quantity(BigDecimal.ONE)
                .unitCost(new BigDecimal("100"))
                .build();

        InvTransactionDTO created = InvTransactionDTO.create(
                RequestContext.of(1L, "tester"), "GI", input);

        assertThat(created.getPricingMethod()).isEqualTo("FIFO");
    }
}
