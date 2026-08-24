package com.xdp.inv.dto;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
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

    @Test
    void lotTransactionCopiesPricingMethodFromInventoryTransaction() {
        InvTransactionDTO transaction = InvTransactionDTO.builder()
                .id(20L)
                .itemId(10L)
                .pricingMethod("FEFO")
                .build();
        LotMasterDTO lot = LotMasterDTO.builder()
                .id(30L)
                .itemId(10L)
                .unit("EA")
                .unitCost(new BigDecimal("100"))
                .build();

        LotTransactionDTO movement = LotTransactionDTO.create(
                RequestContext.of(1L, "tester"), 40L, "GI", "GI",
                transaction, lot, BigDecimal.ONE
        );

        assertThat(movement.getPricingMethod()).isEqualTo("FEFO");
    }

    @Test
    void cancellationCopiesOriginalTransactionPricingMethod() {
        InvHeaderDTO sourceHeader = InvHeaderDTO.builder().code("GI-001").build();
        InvHeader cancelHeader = InvHeader.builder().id(50L).build();
        InvTransactionDTO sourceTransaction = InvTransactionDTO.builder()
                .id(20L)
                .itemId(10L)
                .pricingMethod("LIFO")
                .quantity(BigDecimal.ONE)
                .unitCost(new BigDecimal("100"))
                .totalAmount(new BigDecimal("100"))
                .build();

        InvTransaction cancellation = InvTransaction.ofDocumentCancel(
                RequestContext.of(1L, "tester"), sourceHeader, cancelHeader, sourceTransaction
        );

        assertThat(cancellation.getPricingMethod()).isEqualTo("LIFO");
    }
}
