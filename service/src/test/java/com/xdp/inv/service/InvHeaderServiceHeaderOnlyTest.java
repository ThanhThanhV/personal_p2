package com.xdp.inv.service;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.request.TransactionRequest;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class InvHeaderServiceHeaderOnlyTest {

    @Test
    void nullOrEmptyDetailsAllowHeaderOnlySave() {
        assertThat(InvHeaderService.hasDetailWork(null)).isFalse();
        assertThat(InvHeaderService.hasDetailWork(
                TransactionRequest.<InvTransactionDTO>builder().build())).isFalse();
        assertThat(InvHeaderService.hasDetailWork(
                TransactionRequest.<InvTransactionDTO>builder()
                        .transactions(List.of()).deleteIds(Set.of()).build())).isFalse();
        assertThat(InvHeaderService.hasDetailWork(
                TransactionRequest.<InvTransactionDTO>builder()
                        .transactions(List.of()).deleteIds(Set.of(-1L)).build())).isFalse();
    }

    @Test
    void rowsOrRealDeleteIdsStillInvokeDetailProcessing() {
        assertThat(InvHeaderService.hasDetailWork(
                TransactionRequest.<InvTransactionDTO>builder()
                        .transactions(List.of(InvTransactionDTO.builder().build())).build())).isTrue();
        assertThat(InvHeaderService.hasDetailWork(
                TransactionRequest.<InvTransactionDTO>builder()
                        .transactions(List.of()).deleteIds(Set.of(100L)).build())).isTrue();
    }
}
