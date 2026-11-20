package com.xdp.inv.handler.sync_calculation.gi;

import com.xdp.inv.handler.sync_calculation.CalculationResult;
import com.xdp.inv.service.ConfigService;
import com.xdp.inv.integration.MdInventoryCatalog;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

class GIZeroLotPostingTest {
    @Test
    void legacyZeroRowsAreRemovedFromBothCalculationAndPersistence() {
        LotTransactionDTO zero = LotTransactionDTO.builder().lotId(999L)
                .quantity(new BigDecimal("0.000000")).build();
        LotTransactionDTO movement = LotTransactionDTO.builder().lotId(10L).itemId(1L)
                .unit("KG").unitBase("KG").quantity(BigDecimal.ONE).build();
        CalculationResult result = result(List.of(zero, movement));
        Set<Long> lotIds = new HashSet<>();

        prepare(result, true, lotIds);
        assertThat(result.getValidate()).containsEntry("status", "success");
        assertThat(result.getLotTransactions()).containsExactly(movement);
        assertThat(lotIds).containsExactly(10L);
    }

    @Test
    void zeroOnlyInputCannotReportSuccessfulPosting() {
        CalculationResult result = result(List.of(LotTransactionDTO.builder().quantity(BigDecimal.ZERO).build()));

        GICalculationHandler handler = handler();
        ReflectionTestUtils.setField(handler, "configService", mock(ConfigService.class));
        result.setInvTransactions(List.of(InvTransactionDTO.builder().id(1L).itemId(1L).build()));
        ReflectionTestUtils.invokeMethod(handler, "processCalculation",
                null, new InvHeaderDTO(), result, false, false);
        assertThat(result.getValidate()).containsEntry("status", "error");
        assertThat(result.getLotTransactions()).isEmpty();
    }

    @Test
    void invalidQuantitiesAreErrorsInBothThrowingAndValidationModes() {
        for (LotTransactionDTO invalid : Arrays.asList(null, new LotTransactionDTO(),
                LotTransactionDTO.builder().quantity(BigDecimal.ONE.negate()).build())) {
            CalculationResult result = result(Arrays.asList(invalid));
            prepare(result, false, new HashSet<>());
            assertThat(result.getValidate()).containsEntry("status", "error");
            CalculationResult throwingResult = result(Arrays.asList(invalid));
            assertThatThrownBy(() -> prepare(throwingResult, true, new HashSet<>()))
                    .isInstanceOf(BusinessException.class);
        }
    }

    private CalculationResult result(List<LotTransactionDTO> rows) {
        return CalculationResult.builder().lotTransactions(rows)
                .validate(new HashMap<>(Map.of("status", "success"))).build();
    }

    private GICalculationHandler handler() {
        GICalculationHandler handler = new GICalculationHandler();
        ReflectionTestUtils.setField(handler, "mdCatalog", mock(MdInventoryCatalog.class));
        return handler;
    }

    private void prepare(CalculationResult result, boolean isThrow, Set<Long> lotIds) {
        List<LotTransactionDTO> movements = new ArrayList<>();
        Map<String, Object> validation = ReflectionTestUtils.invokeMethod(handler(), "prepareLotTransactionData",
                null, result.getLotTransactions(), result.getValidate(), isThrow, false,
                new HashSet<>(), new HashSet<>(), new HashSet<>(), new HashSet<>(), lotIds,
                new HashMap<>(), new HashMap<>(), new HashMap<>(), new HashMap<>(),
                new HashMap<>(), new HashMap<>(), new HashMap<>(), movements);
        result.setValidate(validation);
        result.setLotTransactions(movements);
    }
}
