package com.xdp.inv.repository.custom;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.AbstractList;
import java.util.ArrayList;
import java.util.Iterator;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;

import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.anyString;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InvTransactionCustomRepoPricingMethodTest {

    @Test
    void snapshotValidationKeepsMissingMethodPriorityOverMissingStandardCost() {
        InvTransactionDTO missingCost = InvTransactionDTO.builder().isNew(true)
                .pricingMethod("STANDARD_COST").build();
        InvTransactionDTO missingMethod = InvTransactionDTO.builder().isNew(true).build();
        assertThatThrownBy(() -> InvTransactionCustomRepo.validatePricingMethodSnapshots(List.of(missingCost, missingMethod)))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getCode()).isEqualTo(
                                ApplicationConstants.ValidationCode.item_validate_not_found_pricing_method.getCode()));
    }

    @Test
    void statusIsBoundInExistingBatchPassWithoutAnotherScanOfSourceList() throws Exception {
        InvTransactionCustomRepo repository = new InvTransactionCustomRepo() {
            @Override public String getDBSchema() { return "scm_inv_service_h2"; }
        };
        // Vượt batch size mặc định để kiểm tra status ở cả hai batch INSERT.
        List<InvTransactionDTO> rows = new ArrayList<>(3501);
        for (long id = 1; id <= 3501; id++) {
            rows.add(InvTransactionDTO.builder().id(id).isNew(true).status(2)
                    .pricingMethod("MOVING_AVERAGE").build());
        }
        class ScanCountingList extends AbstractList<InvTransactionDTO> {
            int scans;
            @Override public InvTransactionDTO get(int index) { return rows.get(index); }
            @Override public int size() { return rows.size(); }
            @Override public Iterator<InvTransactionDTO> iterator() { scans++; return super.iterator(); }
        }
        ScanCountingList source = new ScanCountingList();
        Connection connection = mock(Connection.class);
        PreparedStatement insert = mock(PreparedStatement.class);
        PreparedStatement update = mock(PreparedStatement.class);
        when(connection.prepareStatement(anyString())).thenAnswer(call ->
                call.getArgument(0, String.class).startsWith("INSERT") ? insert : update);
        repository.processSaveAll(connection, RequestContext.of(137L, "tester"), source, 1);

        // Một lượt validate snapshot và một lượt phân INSERT/UPDATE có sẵn.
        assertThat(source.scans).isEqualTo(2);
        verify(insert, times(3501)).setObject(5, 1);
        verify(insert, times(3501)).addBatch();
        verify(insert, times(2)).executeBatch();
        verify(update, never()).addBatch();
        assertThat(rows.getFirst().getStatus()).isEqualTo(1);
        assertThat(rows.getLast().getStatus()).isEqualTo(1);
    }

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
