package com.xdp.inv.repository;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.jpa.repository.Query;

import static org.assertj.core.api.Assertions.assertThat;

class InvTransactionManualLotQueryContractTest {

    @Test
    void singleAndBatchHeaderReadersKeepTheCompleteSourceReference() throws NoSuchMethodException {
        String single = InvTransactionRepo.class.getMethod("getByInvHeader", Long.class, Long.class)
                .getAnnotation(Query.class).value();
        String batch = InvTransactionRepo.class.getMethod("getByHeaders", Long.class, Set.class)
                .getAnnotation(Query.class).value();

        // Đọc một phiếu phải giữ mã GR nguồn giống đọc batch, không chỉ giữ ID/mã dòng.
        assertThat(single).contains("trans.refId AS refId", "trans.refCode AS refCode",
                "trans.refHeaderCode AS refHeaderCode", "trans.receiptOrderQuantity AS receiptOrderQuantity",
                "trans.companyId = :companyId");
        assertThat(batch).contains("trans.refId AS refId", "trans.refCode AS refCode",
                "trans.refHeaderCode AS refHeaderCode", "trans.receiptOrderQuantity AS receiptOrderQuantity",
                "trans.companyId = :companyId");
    }

    @Test
    void headerSearchAndListQueriesReturnManualLotSnapshotAndCatalogCode() {
        String source = Arrays.stream(InvTransactionRepo.class.getDeclaredMethods())
                .filter(method -> method.getGenericReturnType().getTypeName().contains("ItemTransactionResponse"))
                .map(method -> method.getAnnotation(Query.class))
                .filter(query -> query != null)
                .map(Query::value)
                .collect(Collectors.joining("\n"));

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

        // Chính sách hiện tại lấy từ MD; query chỉ đọc snapshot lô trên giao dịch.
        assertThat(source).doesNotContain("AS itemSerialRequired", "AS itemSerialSupplierRequired",
                "AS itemCode", "AS itemName", "itemSystemSerial", "system_serial", "systemSerial");
        assertThat(source).doesNotContain("JOIN {h-schema}item ", "JOIN Item ", "JOIN Site ", "JOIN Warehouse ");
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
