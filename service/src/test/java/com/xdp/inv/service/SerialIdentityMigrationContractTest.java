package com.xdp.inv.service;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SerialIdentityMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20260917_01__recreate_serial_schema.sql");

    @Test
    void migrationCreatesFinalSerialSchemaWithoutLegacyDataConversion() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("CREATE TABLE scm_inv_service.serial (")
                .contains("CREATE TABLE scm_inv_service.serial_inventory (")
                .contains("CREATE TABLE scm_inv_service.serial_transaction (")
                .contains("ADD COLUMN IF NOT EXISTS serial_supplier_required BOOLEAN DEFAULT FALSE")
                .contains("ADD CONSTRAINT ck_item_serial_supplier_requires_serial CHECK")
                .contains("DROP COLUMN supplier_serial_required")
                .contains("serial_code             VARCHAR(255) NOT NULL")
                .contains("ck_serial_code_format")
                .contains("ck_supplier_serial_code_format")
                .contains("SERIAL_XXXXXXXX")
                .contains("PENDING IMPORT FROM SUPPLIER")
                .doesNotContain("INSERT INTO scm_inv_service.serial")
                .doesNotContain("SET serial_code = NULL");
    }

    @Test
    void migrationStopsWhenLegacyTablesContainDataAndCreatesAllGuards() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("thieu bang nen scm_inv_service.%")
                .contains("SELECT EXISTS (SELECT 1 FROM scm_inv_service.%I LIMIT 1)")
                .contains("con du lieu")
                .contains("DROP TABLE IF EXISTS scm_inv_service.wms_serial")
                .contains("DROP TABLE IF EXISTS scm_inv_service.inv_transaction_serial")
                .contains("HAVING COUNT(*) > 1")
                .contains("CREATE UNIQUE INDEX uk_serial_company_normalized_code")
                .contains("CREATE UNIQUE INDEX uk_serial_company_normalized_supplier_code")
                .contains("CREATE UNIQUE INDEX uk_serial_transaction_draft_reservation")
                .contains("CREATE UNIQUE INDEX uk_serial_transaction_transformation_edge")
                .contains("CREATE UNIQUE INDEX IF NOT EXISTS uk_system_sequence_cid_code")
                .contains("CREATE EXTENSION IF NOT EXISTS pg_trgm")
                .contains("ADD COLUMN IF NOT EXISTS data TEXT");

        assertThat(sql.indexOf("thieu bang nen scm_inv_service.%"))
                .isLessThan(sql.indexOf("CREATE EXTENSION IF NOT EXISTS pg_trgm"));
        assertThat(sql.indexOf("con du lieu"))
                .isLessThan(sql.indexOf("ALTER TABLE scm_inv_service.item"));
    }
}
