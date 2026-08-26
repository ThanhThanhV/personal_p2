package com.xdp.inv.repository.custom;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InvTransactionCustomRepoPricingMethodTest {

    @Test
    void acceptsNewTransactionWithPricingMethodSnapshot() {
        InvTransactionDTO row = InvTransactionDTO.builder()
                .isNew(true)
                .pricingMethod("FIFO")
                .build();

        assertThatCode(() -> InvTransactionCustomRepo.validatePricingMethodSnapshots(List.of(row)))
                .doesNotThrowAnyException();
    }

    @Test
    void rejectsNewTransactionWithoutPricingMethodSnapshot() {
        InvTransactionDTO row = InvTransactionDTO.builder().isNew(true).build();

        assertThatThrownBy(() -> InvTransactionCustomRepo.validatePricingMethodSnapshots(List.of(row)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void permitsLegacyUpdateWithoutSnapshotAndDoesNotOverwriteStoredValue() {
        InvTransactionDTO legacyUpdate = InvTransactionDTO.builder().isNew(false).build();

        assertThatCode(() -> InvTransactionCustomRepo.validatePricingMethodSnapshots(List.of(legacyUpdate)))
                .doesNotThrowAnyException();
        InvTransactionCustomRepo repository = new InvTransactionCustomRepo() {
            @Override
            public String getDBSchema() {
                return "scm_inv_service";
            }
        };
        assertThat(repository.getUpdateSql().toString())
                .contains("pricing_method = COALESCE(?, pricing_method)");
    }
}
