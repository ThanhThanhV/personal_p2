package com.xdp.inv.service;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/** Bao ve schema ledger MRP - Inventory dong bo voi PersistableEntity. */
class PrdInvRefMigrationContractTest {

    private static final Path CREATE_LEDGER = Path.of(
            "src/main/resources/db/migration/"
                    + "V20260928_01__create_prd_inv_ref.sql");

    private static final Path ALIGN_PERSISTABLE = Path.of(
            "src/main/resources/db/migration/"
                    + "V20260928_02__align_prd_inv_ref_persistable_columns.sql");

    @Test
    void followUpMigrationAddsInheritedColumnsWithoutRewritingAppliedMigration()
            throws IOException {
        String createSql = Files.readString(CREATE_LEDGER);
        String alignSql = Files.readString(ALIGN_PERSISTABLE);

        assertThat(createSql)
                .doesNotContain("version BIGINT")
                .doesNotContain("status INTEGER");
        assertThat(alignSql)
                .contains("ADD COLUMN IF NOT EXISTS version BIGINT NOT NULL DEFAULT 0")
                .contains("ADD COLUMN IF NOT EXISTS status INTEGER NOT NULL DEFAULT 1")
                .contains("scm_inv_service.prd_inv_ref");
    }
}
