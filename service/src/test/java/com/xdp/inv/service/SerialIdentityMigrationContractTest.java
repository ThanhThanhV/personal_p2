package com.xdp.inv.service;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class SerialIdentityMigrationContractTest {

    private static final Path MIGRATION = Path.of(
            "src/main/resources/db/migration/V20260908_01__enforce_serial_identity.sql");

    @Test
    void migrationCanonicalizesSupplierCodesAndRejectsLegacyPlaceholders() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("SET serial_code = UPPER(BTRIM(supplier_serial_code))")
                .doesNotContain("source_type = 'supplier'")
                .contains("SET serial_code = NULL")
                .contains("ck_serial_code_not_placeholder")
                .contains("SERIAL_XXXXXXXX")
                .contains("PENDING IMPORT FROM SUPPLIER");
    }

    @Test
    void migrationFailsOnDirtyTenantOrDuplicateIdentityBeforeAddingUniqueIndex() throws IOException {
        String sql = Files.readString(MIGRATION);

        assertThat(sql)
                .contains("company_id phai co du lieu")
                .contains("HAVING COUNT(*) > 1")
                .contains("nhom ma serial bi trung trong company can doi soat")
                .contains("BTRIM(serial_code) !~ '^[A-Za-z0-9._-]+$'")
                .contains("ALTER COLUMN company_id SET NOT NULL")
                .contains("CREATE UNIQUE INDEX uk_serial_company_normalized_code")
                .contains("UPPER(BTRIM(serial_code))");
    }
}
