package com.xdp.inv.migrate.service.inventory;

import com.xdp.lib.utils.MessageContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class InventoryMergeSourceDiagnosticsTest {
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void uncoveredSourceExplainsTheMissingWacCoverageAndOptionalLocationInVietnamese(boolean location) {
        Map<String, Object> row = source();
        row.put("source_table", location ? "LOT_TRANSACTION" : "INV_TRANSACTION");
        row.put("location_code", location ? "BIN-A" : " ");

        InventoryMergeSourceDiagnostics.uncovered(row);

        assertThat(row.get("reasonCode")).isEqualTo("SOURCE_NOT_IN_WORKSPACE");
        assertThat(row.get("reasonMessage").toString()).contains("Phiếu GI-OTHER_20260930_00007",
                "hàng TPS200432", "NM01/KHO01", "đã duyệt nhưng chưa có trong bản dựng WAC",
                "chạy lại WAC toàn bộ").doesNotContain("inventory_migrate.");
        assertThat(row.get("reasonMessage").toString().contains("/BIN-A")).isEqualTo(location);
        assertThat(row.get("reasonMessage").toString())
                .contains(location ? "phân bổ lô" : "dòng hàng");
    }

    @Test
    void changedSourceExplainsActualOldAndNewQuantityPriceTimeAndWarehouse() {
        Map<String, Object> row = source();
        row.put("quantity", new BigDecimal("15.000000"));
        row.put("current_quantity", new BigDecimal("12.500000"));
        row.put("unit_cost", new BigDecimal("20.000000"));
        row.put("current_unit_cost", new BigDecimal("30.000000"));
        row.put("total_amount", new BigDecimal("300.000000"));
        row.put("current_total_amount", new BigDecimal("375.000000"));
        row.put("header_date", Timestamp.from(Instant.parse("2026-09-30T16:00:00Z")));
        row.put("current_header_date", Timestamp.from(Instant.parse("2026-09-30T17:00:00Z")));
        row.put("warehouse_id", 40L);
        row.put("current_warehouse_id", 41L);
        row.put("current_warehouse_code", "KHO02");

        InventoryMergeSourceDiagnostics.changed(row);

        String message = row.get("reasonMessage").toString();
        assertThat(message).contains("Số lượng: lúc dựng WAC = 15, hiện tại = 12.5",
                "Đơn giá: lúc dựng WAC = 20, hiện tại = 30",
                "Thành tiền: lúc dựng WAC = 300, hiện tại = 375",
                "30/09/2026 23:00:00 GMT+7", "01/10/2026 00:00:00 GMT+7",
                "Mã kho: lúc dựng WAC = KHO01, hiện tại = KHO02");
        assertThat((List<?>) row.get("changes")).hasSize(5);
    }

    @Test
    void acceptedReferencePatchDoesNotInventAVersionConflictOrDifferentDecimalScale() {
        Map<String, Object> row = source();
        row.put("version", 2L);
        row.put("current_version", 3L);
        row.put("original_lot_id", null);
        row.put("current_lot_id", 500L);
        row.put("lot_id", 500L);
        row.put("quantity", new BigDecimal("15.0"));
        row.put("current_quantity", new BigDecimal("15.000000"));
        row.put("header_version", 1L);
        row.put("current_header_version", 2L);

        InventoryMergeSourceDiagnostics.changed(row);

        assertThat((List<?>) row.get("changes")).hasSize(1);
        assertThat(row.get("reasonMessage").toString()).contains("Phiên bản phiếu")
                .doesNotContain("Phiên bản dòng", "Mã lô", "Số lượng:");
    }

    @Test
    void deletedSourceIsNotMisrepresentedAsAZeroQuantityOrPriceChange() {
        Map<String, Object> row = source();
        row.put("current_source_present", false);

        InventoryMergeSourceDiagnostics.changed(row);

        assertThat(row.get("reasonCode")).isEqualTo("SOURCE_MISSING");
        assertThat(row.get("reasonMessage").toString()).contains("Không còn tìm thấy bản ghi giao dịch nguồn")
                .doesNotContain("Đơn giá:", "Số lượng:");
    }

    @Test
    void validationSummaryIsVietnameseAndIncludesTheSpecificGroupReason() {
        String group = MessageContext.getMessage("inventory_migrate.source.uncovered", new Object[]{8, 4, 4},
                Locale.forLanguageTag("vi"));
        InventoryWorkspaceValidationException failure = new InventoryWorkspaceValidationException(Map.of(
                "totalErrors", 8L, "issues", List.of(Map.of("message", group))));

        assertThat(failure.getMessage()).contains("8 lỗi", "8 bản ghi giao dịch đã duyệt",
                "chưa được đưa vào bản dựng WAC", "Chưa thể merge").doesNotContain("Source transactions");
    }

    private static Map<String, Object> source() {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("header_code", "GI-OTHER_20260930_00007");
        row.put("item_code", "TPS200432");
        row.put("site_code", "NM01");
        row.put("warehouse_code", "KHO01");
        row.put("source_table", "INV_TRANSACTION");
        row.put("current_source_present", true);
        row.put("current_source_status", 1);
        row.put("current_header_status", 1);
        row.put("source_identity_accepted", true);
        row.put("price_proof_version", 1);
        return row;
    }
}
