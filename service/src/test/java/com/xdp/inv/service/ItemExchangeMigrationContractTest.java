package com.xdp.inv.service;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class ItemExchangeMigrationContractTest {

    @Test
    void historyActionPreservesLegacyMeaningAndSupportsOldWriters() throws IOException {
        String sql = Files.readString(Path.of("src/main/resources/db/migration/"
                + "V20261013_01__add_item_exchange_history_action.sql"));
        assertThat(sql).contains("ALTER TABLE scm_inv_service.item_exchange_history",
                        "ADD COLUMN action VARCHAR(20) NOT NULL DEFAULT 'SNAPSHOT'")
                .doesNotContain("UPDATE ", "DELETE FROM", "DROP ");
    }

    private static final Path PHASE_ONE = Path.of(
            "src/main/resources/db/migration/"
                    + "V20260918_01__harden_item_exchange_quantity_and_history.sql");
    private static final Path BACKFILL = Path.of(
            "src/main/resources/db/migration/"
                    + "V20260918_02__backfill_item_exchange_base_and_history.sql");

    @Test
    void backfillUsesForwardMigrationWithoutChangingPhaseOneResponsibility()
            throws IOException {
        String phaseOne = Files.readString(PHASE_ONE);
        String backfill = Files.readString(BACKFILL);

        assertThat(phaseOne)
                .contains("CREATE TABLE IF NOT EXISTS scm_inv_service.item_exchange_history")
                .contains("ADD COLUMN IF NOT EXISTS whole_quantity_only BOOLEAN")
                .contains("ALTER COLUMN whole_quantity_only SET NOT NULL")
                .contains("DROP COLUMN IF EXISTS quantity_step")
                .doesNotContain("missing_base")
                .doesNotContain("INSERT INTO scm_inv_service.item_exchange_history");
        assertThat(backfill)
                .contains("WITH missing_base AS")
                .contains("NOT EXISTS")
                .contains("'DATA_MIGRATION'")
                .contains("WITH missing_history AS");
    }
    @Test void forwardRepairAuditsChangesWithoutRecomputingHistoricalQuantities() throws IOException {
        var sql = Files.readString(Path.of("src/main/resources/db/migration/V20260918_03__repair_item_exchange_base_and_serial_policy.sql"));
        assertThat(sql).contains("WITH changed AS", "RETURNING e.*", "IS DISTINCT FROM 1", "'DATA_MIGRATION'")
                .contains("INSERT INTO scm_inv_service.item_exchange_history")
                .doesNotContain("inv_transaction", "SET rate");
    }
}
