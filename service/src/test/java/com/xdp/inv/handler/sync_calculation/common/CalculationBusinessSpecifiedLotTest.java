package com.xdp.inv.handler.sync_calculation.common;

import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CalculationBusinessSpecifiedLotTest {

    @Test
    void approvalUsesOnlyLotIdStoredOnLotTransaction() {
        LotMasterDTO first = lot(1L, "2026-08-01T00:00:00Z");
        LotMasterDTO selected = lot(2L, "2026-08-02T00:00:00Z");
        LotTransactionDTO movement = LotTransactionDTO.builder().lotId(2L).build();

        assertThat(CalculationBusiness.resolveCandidateLots(
                movement, List.of(first, selected), "FIFO", false))
                .extracting(LotMasterDTO::getId)
                .containsExactly(2L);
    }

    @Test
    void lotMethodNeverFallsBackToAutomaticAllocationWithoutStoredLotId() {
        LotTransactionDTO movement = new LotTransactionDTO();

        assertThat(CalculationBusiness.resolveCandidateLots(
                movement, List.of(lot(1L, "2026-08-01T00:00:00Z")), "LOT", false))
                .isEmpty();
    }

    @Test
    void manualSpecificCostNeverFallsBackToAutomaticAllocationWithoutStoredLotId() {
        LotTransactionDTO movement = new LotTransactionDTO();

        assertThat(CalculationBusiness.resolveCandidateLots(
                movement, List.of(lot(1L, "2026-08-01T00:00:00Z")), "MANUAL_SPECIFIC_COST", false))
                .isEmpty();
    }

    private LotMasterDTO lot(Long id, String receiverDate) {
        return LotMasterDTO.builder()
                .id(id)
                .receiverDate(Instant.parse(receiverDate))
                .build();
    }
}
