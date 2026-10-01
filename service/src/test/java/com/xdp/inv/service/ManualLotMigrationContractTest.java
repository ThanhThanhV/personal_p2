package com.xdp.inv.service;

import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotBinding;
import com.xdp.inv.model.LotCatalog;
import com.xdp.inv.model.LotMaster;
import jakarta.persistence.Table;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

class ManualLotMigrationContractTest {

    private static final Path FOUNDATION = Path.of(
            "src/main/resources/db/migration/"
                    + "V20260915_01__add_manual_lot_catalog_foundation.sql");
    private static final Path ADJUSTMENT_FIX = Path.of(
            "src/main/resources/db/migration/"
                    + "V20260929_01__remove_global_manual_lot_selection_check.sql");
    private static final Path HARDENING_FIX = Path.of(
            "src/main/resources/db/migration/"
                    + "V20261001_01__harden_manual_lot_schema_without_foreign_keys.sql");

    @Test
    void adjustmentMigrationRemovesOnlyGlobalManualLotCheck() throws IOException {
        String sql = Files.readString(ADJUSTMENT_FIX);

        assertThat(sql)
                .contains("DROP CONSTRAINT IF EXISTS inv_transaction_manual_lot_selection_chk")
                .doesNotContain("inv_transaction_selected_lot_catalog_fk")
                .doesNotContain("DROP COLUMN");
    }

    @Test
    void lotBindingLeavesCrossTableRelationsToApplicationCode() throws IOException {
        String sql = Files.readString(FOUNDATION) + Files.readString(HARDENING_FIX);

        assertThat(sql)
                .doesNotContain("FOREIGN KEY")
                .doesNotContain("REFERENCES scm_inv_service.item(company_id, id)")
                .doesNotContain("REFERENCES scm_inv_service.lot_catalog(id)");
    }

    @Test
    void foundationCreatesNewTablesDirectlyInTheirFinalShape() throws IOException {
        String sql = Files.readString(FOUNDATION);

        assertThat(sql)
                .doesNotContain("CONSTRAINT")
                .doesNotContain("CHECK")
                .contains("lot_binding_uq_catalog_scope")
                .doesNotContain("parent_binding_id")
                .doesNotContain("lot_catalog_state_chk")
                .doesNotContain("lot_binding_uq_warehouse")
                .doesNotContain("lot_binding_uq_location");

        Path migrationDirectory = FOUNDATION.getParent();
        assertThat(migrationDirectory.resolve(
                "V20260916_01__simplify_lot_catalog_status_and_code.sql")).doesNotExist();
        assertThat(migrationDirectory.resolve(
                "V20260916_02__make_lot_binding_levels_independent.sql")).doesNotExist();
    }

    @Test
    void migrationIndexesAreDeclaredByTheirEntities() throws IOException {
        String sql = Files.readString(FOUNDATION) + Files.readString(HARDENING_FIX);
        Set<String> entityIndexes = Set.of(
                LotCatalog.class, LotBinding.class, InvTransaction.class, LotMaster.class)
                .stream()
                .flatMap(type -> Arrays.stream(type.getAnnotation(Table.class).indexes()))
                .map(jpaIndex -> jpaIndex.name())
                .collect(Collectors.toSet());

        assertThat(entityIndexes).contains(
                "lot_catalog_uq_company_code",
                "lot_catalog_idx_eligible",
                "lot_binding_uq_catalog_scope",
                "lot_binding_idx_storage",
                "lot_binding_idx_exact_active",
                "inv_transaction_idx_selected_lot_catalog",
                "lot_master_idx_lot_catalog",
                "lot_master_uq_manual_binding");
        entityIndexes.stream()
                .filter(index -> index.contains("lot_catalog")
                        || index.contains("lot_binding")
                        || index.contains("manual_binding"))
                .forEach(index -> assertThat(sql).contains(index));
    }
}
