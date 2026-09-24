package com.xdp.inv.repository.custom;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.math.BigDecimal;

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
    void acceptsOfficialCodeAndKeepsExistingSnapshot() {
        InvTransactionDTO newAverage = InvTransactionDTO.builder()
                .isNew(true)
                .pricingMethod("MOVING_AVERAGE")
                .build();
        InvTransactionDTO legacyStored = InvTransactionDTO.builder()
                .isNew(false)
                .pricingMethod("STANDARD_COST")
                .build();

        InvTransactionCustomRepo.validatePricingMethodSnapshots(List.of(newAverage, legacyStored));

        assertThat(newAverage.getPricingMethod()).isEqualTo("MOVING_AVERAGE");
        assertThat(legacyStored.getPricingMethod()).isEqualTo("STANDARD_COST");
    }

    @Test
    void rejectsLegacyCodeForNewTransactions() {
        InvTransactionDTO row = InvTransactionDTO.builder()
                .isNew(true)
                .pricingMethod("AVG")
                .build();

        assertThatThrownBy(() -> InvTransactionCustomRepo.validatePricingMethodSnapshots(List.of(row)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void rejectsNewTransactionWithoutPricingMethodSnapshot() {
        InvTransactionDTO row = InvTransactionDTO.builder().isNew(true).build();

        assertThatThrownBy(() -> InvTransactionCustomRepo.validatePricingMethodSnapshots(List.of(row)))
                .isInstanceOf(BusinessException.class);
    }

    @Test
    void standardCostTransactionRequiresPositiveSnapshot() {
        InvTransactionDTO missing = InvTransactionDTO.builder()
                .isNew(true).pricingMethod("STANDARD_COST").build();
        InvTransactionDTO valid = InvTransactionDTO.builder()
                .isNew(true).pricingMethod("STANDARD_COST")
                .standardCost(new BigDecimal("80")).build();

        assertThatThrownBy(() -> InvTransactionCustomRepo.validatePricingMethodSnapshots(List.of(missing)))
                .isInstanceOf(BusinessException.class);
        assertThatCode(() -> InvTransactionCustomRepo.validatePricingMethodSnapshots(List.of(valid)))
                .doesNotThrowAnyException();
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
                .contains("pricing_method = COALESCE(?, pricing_method)")
                .contains("standard_cost = COALESCE(?, standard_cost)");
    }

    @Test
    void insertAndUpdatePersistHistoricalBaseSnapshot() {
        InvTransactionCustomRepo repository = new InvTransactionCustomRepo() {
            @Override
            public String getDBSchema() {
                return "scm_inv_service";
            }
        };

        assertThat(repository.getInsertSql().toString())
                .contains("quantity, unit, base_quantity, base_unit, item_packaging_id");
        assertThat(repository.getUpdateSql().toString())
                .contains("quantity = ?, unit = ?, base_quantity = ?, base_unit = ?");
    }
}
