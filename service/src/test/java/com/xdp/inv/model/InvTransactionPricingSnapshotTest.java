package com.xdp.inv.model;

import com.xdp.inv.dto.response.InvTransactionResponse;
import com.xdp.lib.dto.RequestContext;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;

import java.util.List;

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
                .pricingMethod("MOVING_AVERAGE")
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
                .pricingMethod("MOVING_AVERAGE")
                .build();

        existing.update(context, "GI", request);

        assertThat(existing.getPricingMethod()).isEqualTo("MOVING_AVERAGE");
    }

    @Test
    void entityUpdateKeepsSnapshotWhenItemDoesNotChange() {
        InvTransaction existing = InvTransaction.builder()
                .itemId(100L)
                .pricingMethod("FIFO")
                .build();
        InvTransactionDTO request = InvTransactionDTO.builder()
                .itemId(100L)
                .pricingMethod("MOVING_AVERAGE")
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
                .pricingMethod("MOVING_AVERAGE")
                .build();

        existing.update(context, request);

        assertThat(existing.getPricingMethod()).isEqualTo("MOVING_AVERAGE");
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

    @Test
    void detailResponseExposesStoredSnapshot() {
        InvTransaction transaction = InvTransaction.builder()
                .itemId(100L)
                .pricingMethod("MOVING_AVERAGE")
                .build();

        InvTransactionResponse response = InvTransactionResponse.of(
                transaction, "ITEM-01", "SITE-01", "WH-01", null, List.of(), List.of());

        assertThat(response.getPricingMethod()).isEqualTo("MOVING_AVERAGE");
    }
}
