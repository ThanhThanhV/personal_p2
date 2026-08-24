package com.xdp.inv.model;

import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class InvTransactionPricingSnapshotTest {

    private final RequestContext context = RequestContext.of(10L, "tester");

    @Test
    void dtoUpdateKeepsSnapshotWhenItemDoesNotChange() {
        InvTransactionDTO existing = InvTransactionDTO.builder()
                .itemId(100L)
                .pricingMethod("FIFO")
                .build();
        InvTransactionDTO request = InvTransactionDTO.builder()
                .itemId(100L)
                .pricingMethod("AVERAGE")
                .build();

        existing.update(context, "GI", request);

        assertThat(existing.getPricingMethod()).isEqualTo("FIFO");
    }

    @Test
    void dtoUpdateTakesCurrentMethodWhenItemChanges() {
        InvTransactionDTO existing = InvTransactionDTO.builder()
                .itemId(100L)
                .pricingMethod("FIFO")
                .build();
        InvTransactionDTO request = InvTransactionDTO.builder()
                .itemId(200L)
                .pricingMethod("AVERAGE")
                .build();

        existing.update(context, "GI", request);

        assertThat(existing.getPricingMethod()).isEqualTo("AVERAGE");
    }

    @Test
    void entityUpdateKeepsSnapshotWhenItemDoesNotChange() {
        InvTransaction existing = InvTransaction.builder()
                .itemId(100L)
                .pricingMethod("FIFO")
                .build();
        InvTransactionDTO request = InvTransactionDTO.builder()
                .itemId(100L)
                .pricingMethod("AVERAGE")
                .build();

        existing.update(context, request);

        assertThat(existing.getPricingMethod()).isEqualTo("FIFO");
    }

    @Test
    void legacyTransactionWithoutSnapshotIsFilledDuringUpdate() {
        InvTransaction existing = InvTransaction.builder()
                .itemId(100L)
                .build();
        InvTransactionDTO request = InvTransactionDTO.builder()
                .itemId(100L)
                .pricingMethod("AVERAGE")
                .build();

        existing.update(context, request);

        assertThat(existing.getPricingMethod()).isEqualTo("AVERAGE");
    }

    @Test
    void cancellationCopiesOriginalTransactionSnapshot() {
        InvHeaderDTO originalHeader = InvHeaderDTO.builder().code("GI-001").build();
        InvHeader cancelHeader = InvHeader.builder().id(500L).build();
        InvTransactionDTO originalTransaction = InvTransactionDTO.builder()
                .id(600L)
                .itemId(100L)
                .pricingMethod("FIFO")
                .build();

        InvTransaction cancellation = InvTransaction.ofDocumentCancel(
                context, originalHeader, cancelHeader, originalTransaction);

        assertThat(cancellation.getPricingMethod()).isEqualTo("FIFO");
        assertThat(cancellation.getRefId()).isEqualTo(600L);
    }
}
