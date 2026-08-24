package com.xdp.inv.handler.sync_calculation;

import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AbstractCalculationHandlerUnitValidationTest {

    private final ExposedCalculationHandler handler = new ExposedCalculationHandler();

    @Test
    void shouldNormalizeCalculationUnits() {
        InvTransactionDTO row = InvTransactionDTO.builder()
                .unit(" kg ")
                .unitBase(" ea ")
                .build();

        Map<String, Object> validate = handler.validateUnit(
                row, new HashMap<>(Map.of("status", "success")), false
        );

        assertThat(validate.get("status")).isEqualTo("success");
        assertThat(row.getUnit()).isEqualTo("KG");
        assertThat(row.getUnitBase()).isEqualTo("EA");
    }

    @Test
    void shouldReturnValidationMessageWhenThrowIsDisabled() {
        InvTransactionDTO row = InvTransactionDTO.builder().unit("A B").build();

        Map<String, Object> validate = handler.validateUnit(
                row, new HashMap<>(Map.of("status", "success")), false
        );

        assertThat(validate.get("status")).isEqualTo("error");
        assertThat(validate.get("messages")).asList().isNotEmpty();
    }

    @Test
    void shouldThrowWhenThrowModeIsEnabled() {
        InvTransactionDTO row = InvTransactionDTO.builder().unit("H\u1ED8P").build();

        assertThatThrownBy(() -> handler.validateUnit(
                row, new HashMap<>(Map.of("status", "success")), true
        )).isInstanceOf(BusinessException.class);
    }

    private static class ExposedCalculationHandler extends AbstractCalculationHandler {
        Map<String, Object> validateUnit(
                InvTransactionDTO transaction,
                Map<String, Object> validate,
                boolean isThrow
        ) {
            return validateAndNormalizeCalculationUnit(transaction, validate, isThrow);
        }

        @Override
        protected void saveBatchOptionAll(
                Connection connection,
                RequestContext context,
                InvHeaderDTO invHeaderDTO,
                CalculationResult rs,
                boolean isSync
        ) {
            // Khong luu du lieu trong unit test validate.
        }
    }
}
