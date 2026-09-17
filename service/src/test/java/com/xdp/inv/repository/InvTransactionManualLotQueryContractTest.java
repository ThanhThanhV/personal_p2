package com.xdp.inv.repository;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class InvTransactionManualLotQueryContractTest {

    @Test
    void headerSearchAndListQueriesReturnManualLotSnapshotAndCatalogCode() throws IOException {
        String source = Files.readString(Path.of(
                "src/main/java/com/xdp/inv/repository/InvTransactionRepo.java"));

        assertThat(occurrences(source,
                "COALESCE(trans.use_manual_lot, FALSE) AS useManualLot"))
                .isEqualTo(2);
        assertThat(occurrences(source,
                "trans.selected_lot_catalog_id AS selectedLotCatalogId"))
                .isEqualTo(2);
        assertThat(occurrences(source,
                "selected_catalog.code AS selectedLotCatalogCode"))
                .isEqualTo(2);
        assertThat(occurrences(source,
                "LEFT JOIN {h-schema}lot_catalog selected_catalog"))
                .isEqualTo(2);

        assertThat(occurrences(source, "AS itemSerialRequired")).isEqualTo(4);
        assertThat(occurrences(source, "AS itemSupplierSerialRequired")).isEqualTo(4);
        assertThat(occurrences(source, "AS itemSystemSerial")).isEqualTo(4);
        assertThat(occurrences(source,
                "COALESCE(i.serial_required, FALSE) AS itemSerialRequired")).isEqualTo(2);
        assertThat(occurrences(source,
                "COALESCE(i.supplier_serial_required, FALSE) AS itemSupplierSerialRequired")).isEqualTo(2);
        assertThat(occurrences(source,
                "COALESCE(i.system_serial, TRUE) AS itemSystemSerial")).isEqualTo(2);

        // Hai API JPQL cũ theo header cũng phải trả snapshot MANUAL giống /search và /list.
        assertThat(occurrences(source,
                "COALESCE(trans.useManualLot, false) AS useManualLot")).isEqualTo(2);
        assertThat(occurrences(source,
                "trans.selectedLotCatalogId AS selectedLotCatalogId")).isEqualTo(2);
        assertThat(occurrences(source,
                "selectedCatalog.code AS selectedLotCatalogCode")).isEqualTo(2);
    }

    private static int occurrences(String source, String value) {
        return source.split(java.util.regex.Pattern.quote(value), -1).length - 1;
    }
}
