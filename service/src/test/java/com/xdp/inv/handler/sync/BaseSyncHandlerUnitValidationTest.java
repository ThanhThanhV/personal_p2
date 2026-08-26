package com.xdp.inv.handler.sync;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BaseSyncHandlerUnitValidationTest {

    private final ExposedSyncHandler handler = new ExposedSyncHandler();

    @Test
    void shouldNormalizeUnitAndUnitBase() {
        InvTransactionDTO row = InvTransactionDTO.builder()
                .unit(" kg ")
                .unitBase(" ea ")
                .build();

        handler.validateUnit(row);

        assertThat(row.getUnit()).isEqualTo("KG");
        assertThat(row.getUnitBase()).isEqualTo("EA");
    }

    @Test
    void shouldThrowForInvalidSyncUnit() {
        InvTransactionDTO row = InvTransactionDTO.builder().unit("A B").build();

        assertThatThrownBy(() -> handler.validateUnit(row))
                .isInstanceOf(BusinessException.class);
    }

    private static class ExposedSyncHandler extends BaseSyncHandler {
        @Override
        public List<ApplicationConstants.TransactionType> getTypes() {
            return List.of(ApplicationConstants.TransactionType.GI);
        }

        void validateUnit(InvTransactionDTO transaction) {
            validateAndNormalizeUnit(transaction);
        }
    }
}
