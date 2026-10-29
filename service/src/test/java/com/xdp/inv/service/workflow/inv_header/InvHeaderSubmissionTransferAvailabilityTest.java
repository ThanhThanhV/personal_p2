package com.xdp.inv.service.workflow.inv_header;

import com.xdp.inv.model.LotMaster;
import com.xdp.lib.exceptions.BusinessException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InvHeaderSubmissionTransferAvailabilityTest {

    @Test
    void rejectsAggregatedCurrentRowsThatExceedOneLot() {
        LotMaster lot = LotMaster.builder().id(10L).available(new BigDecimal("10")).build();

        assertThatThrownBy(() -> InvHeaderSubmissionValidator.validateAggregatedLotAvailability(
                Map.of(10L, lot),
                Map.of(),
                Map.of(10L, new BigDecimal("12"))))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void includesOtherPendingDocumentsInLotAvailability() {
        LotMaster lot = LotMaster.builder().id(10L).available(new BigDecimal("10")).build();

        assertThatThrownBy(() -> InvHeaderSubmissionValidator.validateAggregatedLotAvailability(
                Map.of(10L, lot),
                Map.of(10L, new BigDecimal("6")),
                Map.of(10L, new BigDecimal("5"))))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void acceptsExactRemainingLotAvailability() {
        LotMaster lot = LotMaster.builder().id(10L).available(new BigDecimal("10")).build();

        assertThatCode(() -> InvHeaderSubmissionValidator.validateAggregatedLotAvailability(
                Map.of(10L, lot),
                Map.of(10L, new BigDecimal("4")),
                Map.of(10L, new BigDecimal("6"))))
                .doesNotThrowAnyException();
    }
}
