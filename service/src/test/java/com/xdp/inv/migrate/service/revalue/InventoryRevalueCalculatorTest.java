package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.Set;
import java.util.List;

import static com.xdp.inv.migrate.service.revalue.RevalueRows.decimal;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryRevalueCalculatorTest {

    @Test
    void sameInstantFullyCancelledIssueIsNeutralEvenAfterItsLotWasConsumed() {
        RevalueRows rows = RevalueFixture.neutralIssuePair();
        new InventoryRevalueCalculator(rows, Set.of(20L)).calculateBackdated(true);
        assertThat(decimal(rows.get("lot_master", 501), "available")).isEqualByComparingTo("50");
        assertThat(decimal(rows.get("item_site", 200), "available")).isEqualByComparingTo("90");
        assertThat(decimal(rows.get("inv_transaction", 107), "total_amount")).isEqualByComparingTo("10000");
        assertThat(decimal(rows.get("inv_transaction", 108), "total_amount")).isEqualByComparingTo("10000");
        assertThat(decimal(rows.get("lot_history", 2008), "available")).isEqualByComparingTo("150");
        assertThat(decimal(rows.get("lot_history", 2009), "available")).isEqualByComparingTo("50");
        assertThat(decimal(rows.get("inv_accounting", 1080), "amount")).isEqualByComparingTo("-10000");
        assertThat(rows.all("warehouse_monthly_summary").stream()
                .filter(row -> row.path("warehouse_id").asLong() == 10
                        && "2026-08-01".equals(row.path("month_date").asText())))
                .singleElement().satisfies(row -> {
                    assertThat(decimal(row, "closing_qty")).isEqualByComparingTo("75");
                    // July: (6000 + 5000) / (60 + 25); August xuất 10, còn 75.
                    // Cặp hủy không được đưa thêm 100 đơn vị vào mẫu số bình quân.
                    assertThat(decimal(row, "closing_amount")).isEqualByComparingTo("9705.882353");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"later", "partial", "lot", "notCancelled", "duplicate"})
    void neutralCancellationNeverHidesUnprovenOrIncompletePairs(String fault) {
        RevalueRows rows = RevalueFixture.neutralIssuePair();
        switch (fault) {
            case "later" -> rows.get("inv_header", 8).put("trans_date", "2026-08-21T00:00:00+07:00");
            case "partial" -> rows.get("lot_transaction", 1009).put("quantity", 99);
            case "lot" -> rows.get("lot_transaction", 1009).put("lot_id", 503);
            case "notCancelled" -> rows.get("inv_header", 7).put("canceled", false);
            case "duplicate" -> {
                RevalueFixture.header(rows, 9, "DUPLICATE-REV", "GI", "2026-08-20", 10000);
                rows.get("inv_header", 9).put("ref_type", "DOCUMENT-CANCEL").put("ref_code", "GI-CANCELLED");
                RevalueFixture.line(rows, 109, 9, 100, 100, 10000, 10);
                rows.get("inv_transaction", 109).put("ref_id", 107);
            }
            default -> throw new IllegalArgumentException(fault);
        }
        assertThatThrownBy(() -> new InventoryRevalueCalculator(rows, Set.of(20L)).calculateBackdated(true))
                .isInstanceOf(InventoryWorkspaceValidationException.class);
    }


    @Test
    void backdateRepairsOnlyProvenLegacyCancellationAllocationReference() {
        RevalueRows rows = RevalueFixture.neutralIssuePair();
        rows.get("lot_history", 2008).put("inv_transaction_id", 1009).put("site_id", 1).put("warehouse_id", 10)
                .put("unit", "EA");
        new InventoryRevalueCalculator(rows, Set.of(20L)).calculateBackdated(true);
        assertThat(rows.get("lot_history", 2008).path("inv_transaction_id").asLong()).isEqualTo(108);
        assertThat(RevalueRows.object(rows.get("lot_history", 2008).get("old_data"))
                .path("legacyCancellationAllocationId").asLong()).isEqualTo(1009);
        assertThat(rows.changes()).anySatisfy(change -> {
            assertThat(change.table()).isEqualTo("lot_history");
            assertThat(change.id()).isEqualTo(2008);
            assertThat(change.fields().path("inv_transaction_id").asLong()).isEqualTo(108);
        });
    }

    @ParameterizedTest
    @ValueSource(strings = {"company_id", "inv_header_id", "lot_id", "warehouse_id", "quantity"})
    void legacyCancellationMappingNeverGuessesWhenEvidenceDiffers(String field) {
        RevalueRows rows = RevalueFixture.neutralIssuePair();
        rows.get("lot_history", 2008).put("inv_transaction_id", 1009).put("site_id", 1)
                .put("warehouse_id", 10).put("unit", "EA").put(field, 999);
        InventoryRecoveryEvidence.repairCancellationHistoryReferences(rows);
        assertThat(rows.get("lot_history", 2008).path("inv_transaction_id").asLong()).isEqualTo(1009);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void cancellingAnOldReceiptRepricesLaterIssuesAndCarriesCorrectedMonthlyBalances(boolean hasAllocation) {
        RevalueRows rows = RevalueFixture.company();
        RevalueFixture.header(rows, 7, "CANCEL-GR-2", "GR", "2026-07-10", 5000);
        rows.get("inv_header", 7).put("ref_type", "DOCUMENT-CANCEL").put("ref_code", "GR-2");
        rows.get("inv_header", 5).put("canceled", true);
        RevalueFixture.line(rows, 107, 7, 25, 200, 5000, 10);
        rows.get("inv_transaction", 107).put("ref_id", 105);
        rows.get("inv_accounting", 1070).put("amount", -5000);
        rows.get("inv_accounting", 1071).put("amount", -5000);
        rows.get("inv_transaction", 107).put("lot_id", 503);
        if (hasAllocation) {
            RevalueFixture.allocation(rows, 1008, 107, 7, 503, 10, 25, 200, "", "");
        }
        RevalueFixture.history(rows, 2008, 7, 107, 503, 25, 0, 65, 100, "DECREASE");
        rows.get("lot_history", 2008).put("site_id", 1).put("warehouse_id", 10);
        rows.get("lot_master", 503).put("available", 0);
        rows.get("item_site", 200).put("available", 65);
        rows.get("item_warehouse", 301).put("on_hand", 50).put("available", 43);

        new InventoryRevalueCalculator(rows, Set.of(20L)).calculateBackdated(true);

        assertThat(decimal(rows.get("inv_transaction", 106), "total_amount")).isEqualByComparingTo("1000");
        assertThat(decimal(rows.get("inv_accounting", 1060), "amount")).isEqualByComparingTo("1000");
        assertThat(decimal(rows.get("inv_accounting", 1061), "amount")).isEqualByComparingTo("1000");
        assertThat(decimal(rows.get("item_site", 200), "average_cost")).isEqualByComparingTo("100");
        assertThat(rows.changes()).noneMatch(change -> "lot_transaction".equals(change.table()) && change.id() < 0);
        for (String month : List.of("2026-08-01", "2026-09-01", "2026-10-01")) {
            assertThat(rows.all("warehouse_monthly_summary").stream()
                    .filter(row -> row.path("warehouse_id").asLong() == 10 && month.equals(row.path("month_date").asText())))
                    .singleElement().satisfies(row -> {
                        assertThat(decimal(row, "closing_qty")).isEqualByComparingTo("50");
                        assertThat(decimal(row, "closing_amount")).isEqualByComparingTo("5000");
                    });
        }
    }

    @Test
    void backdatedReplayRepairsHistoryWithoutChangingSourceQuantities() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("lot_history", 2001).put("available", -999);
        rows.get("item_warehouse_history", 4001).put("on_hand", -999).put("available", -999);
        rows.get("item_site_history", 3001).put("available", -999);
        BigDecimal quantity = decimal(rows.get("inv_transaction", 101), "quantity");
        new InventoryRevalueCalculator(rows, Set.of(20L)).calculateBackdated(false);
        assertThat(decimal(rows.get("lot_history", 2001), "available")).isEqualByComparingTo("100");
        assertThat(decimal(rows.get("item_warehouse_history", 4001), "on_hand")).isEqualByComparingTo("100");
        assertThat(decimal(rows.get("item_site_history", 3001), "available")).isEqualByComparingTo("100");
        assertThat(decimal(rows.get("inv_transaction", 101), "quantity")).isEqualByComparingTo(quantity);
        assertThat(rows.changes()).noneMatch(change -> "warehouse_monthly_summary".equals(change.table()));
    }

    @Test
    void earlierReceiptRepricesDownstreamIssuesAndAccounting() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_header", 5).put("trans_date", "2026-06-11T00:00:00+07:00");
        new InventoryRevalueCalculator(rows, Set.of(20L)).calculateBackdated(true);
        assertThat(decimal(rows.get("inv_transaction", 102), "total_amount")).isGreaterThan(new BigDecimal("2000"));
        assertThat(decimal(rows.get("inv_accounting", 1020), "amount"))
                .isEqualByComparingTo(decimal(rows.get("inv_transaction", 102), "total_amount"));
        assertThat(decimal(rows.get("item_site", 200), "available")).isEqualByComparingTo("90");
    }

    @Test
    void recoveryAlignsLotWarehouseAndSiteHistoryWhenTransferAndEarlierIdIssueShareBusinessDate() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_header", 2).put("trans_date", "2026-06-20T00:00:00+07:00");
        new InventoryRevalueCalculator(rows, Set.of(20L)).calculateRecovery(RevalueFixture.request("GR-1", 101, null));
        assertThat(decimal(rows.get("lot_history", 2002), "available")).isEqualByComparingTo("60");
        assertThat(decimal(rows.get("lot_history", 2003), "available")).isEqualByComparingTo("80");
        assertThat(decimal(rows.get("item_warehouse_history", 4002), "on_hand")).isEqualByComparingTo("60");
        assertThat(decimal(rows.get("item_warehouse_history", 4003), "on_hand")).isEqualByComparingTo("80");
        new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null));
    }

    @Test
    void invoiceValueOnlyRecoveryChangesWacAndCheckpointMoneyWithoutChangingPhysicalQuantity() {
        RevalueRows rows = RevalueFixture.company();
        RevalueFixture.header(rows, 7, "ADJ-INVOICE", "ADJ-OUT", "2026-09-10", 500);
        rows.get("inv_header", 7).put("type", "INVOICE");
        RevalueFixture.line(rows, 107, 7, 0, 140000, 500, 10);
        rows.get("inv_transaction", 107).put("pricing_method", "AVERAGE_PERIOD");
        RevalueFixture.allocation(rows, 1008, 107, 7, 501, 10, 0, 140000, "", "");
        RevalueFixture.history(rows, 2008, 7, 107, 501, 0, 50, 90, 125, "DECREASE");
        new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null));
        assertThat(decimal(rows.get("item_site", 200), "available")).isEqualByComparingTo("90");
        assertThat(decimal(rows.get("item_site", 200), "average_cost")).isEqualByComparingTo("119.444444");
        assertThat(decimal(rows.get("lot_master", 501), "available")).isEqualByComparingTo("50");
        assertThat(decimal(rows.get("lot_master", 501), "unit_cost")).isEqualByComparingTo("100");
        assertThat(decimal(rows.get("inv_transaction", 107), "total_amount")).isEqualByComparingTo("500");
        assertThat(rows.all("warehouse_monthly_summary").stream()
                .filter(row -> "2026-09-01".equals(RevalueRows.text(row, "month_date")))
                .map(row -> decimal(row, "export_amount"))).contains(new BigDecimal("500.000000"));
    }

    @Test
    void recoveryPreservesPeriodPricesAndAccountingInsteadOfConvertingThemToMovingAverage() {
        RevalueRows rows = RevalueFixture.company();
        rows.all("inv_transaction").forEach(line -> line.put("pricing_method", "AVERAGE_PERIOD"));
        rows.get("inv_transaction", 102).put("unit_cost", 0).put("total_amount", 0);
        rows.get("inv_accounting", 1020).put("amount", 0);
        rows.get("inv_accounting", 1021).put("amount", 0);
        rows.get("lot_transaction", 1002).put("unit_cost", 0).put("unit_cost_at_time", 77);
        new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null));
        assertThat(decimal(rows.get("inv_transaction", 102), "total_amount")).isEqualByComparingTo("0");
        assertThat(decimal(rows.get("inv_accounting", 1020), "amount")).isEqualByComparingTo("0");
        assertThat(decimal(rows.get("lot_transaction", 1002), "unit_cost")).isEqualByComparingTo("0");
        assertThat(decimal(rows.get("lot_transaction", 1002), "unit_cost_at_time")).isEqualByComparingTo("77");
        assertThat(decimal(rows.get("lot_master", 501), "unit_cost")).isEqualByComparingTo("100");
        assertThat(rows.changes()).noneMatch(change -> "lot_transaction".equals(change.table())
                || "inv_accounting".equals(change.table()));
        assertThat(rows.changes().stream().filter(change -> "inv_transaction".equals(change.table()))
                .map(change -> change.fields().toString())).noneMatch(fields -> fields.contains("unit_cost")
                        || fields.contains("total_amount"));
        assertThat(RevalueRows.object(rows.get("inv_transaction", 102).get("data"))
                .path("inventoryRecoveryPeriodicPricing").asText()).isEqualTo("PRESERVED_PENDING_PERIOD_RUN");
    }

    @Test
    void directPriceAndAmountMismatchIsRejectedInsteadOfSilentlyChoosingAnOldValue() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_transaction", 101).put("unit_cost", 130);
        assertThatThrownBy(() -> calculate(rows, RevalueFixture.request("GR-1", 101, null)))
                .hasMessageContaining("Đơn giá × số lượng khác thành tiền");
    }

    @Test
    void receiptWithoutAllocationCanReplayOnlyAfterRecoveryHasProvedItsUniqueLot() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("lot_transaction", 1001).put("status", 0);
        rows.get("inv_transaction", 101).put("lot_id", 501);
        ObjectNode old = RevalueRows.object(rows.get("lot_history", 2001).get("old_data"));
        ObjectNode proof = old.putObject("inventoryRebuild").put("valuationEngine", InventoryRevalueCalculator.ENGINE);
        proof.putArray("links").addObject().put("sourceTable", "INV_TRANSACTION").put("sourceId", 101)
                .put("resolvedLotId", 501);
        rows.get("lot_history", 2001).set("old_data", old);

        calculate(rows, RevalueFixture.request("GR-1", 101, "120"));

        assertThat(decimal(rows.get("inv_transaction", 106), "total_amount")).isEqualByComparingTo("1400");
        assertThat(rows.changes()).noneMatch(change -> "lot_transaction".equals(change.table()) && change.id() < 0);
        assertThat(rows.get("lot_transaction", 1001).path("status").asInt()).isZero();
    }

    @Test
    void missingAllocationWithoutRecoveryProofDoesNotInventAMovement() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("lot_transaction", 1001).put("status", 0);
        rows.get("inv_transaction", 101).put("lot_id", 501);
        assertThatThrownBy(() -> calculate(rows, RevalueFixture.request("GR-1", 101, "120")))
                .hasMessageContaining("Thiếu lot_transaction");
    }

    @Test
    void backdateAcceptsManualReceiptWithUniqueMatchingPostedLotHistory() {
        RevalueRows rows = manualReceiptWithoutAllocation();

        new InventoryRevalueCalculator(rows, Set.of(20L)).calculateBackdated(true);

        assertThat(decimal(rows.get("inv_transaction", 102), "total_amount")).isEqualByComparingTo("2000");
        assertThat(decimal(rows.get("lot_history", 2001), "available")).isEqualByComparingTo("100");
        assertThat(rows.changes()).noneMatch(change -> "lot_transaction".equals(change.table()) && change.id() < 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"quantity", "warehouse_id", "lot_id", "inv_header_id"})
    void backdateRejectsReceiptHistoryWhichDoesNotProveTheAllocation(String field) {
        RevalueRows rows = manualReceiptWithoutAllocation();
        rows.get("lot_history", 2001).put(field, 999);

        assertThatThrownBy(() -> new InventoryRevalueCalculator(rows, Set.of(20L)).calculateBackdated(true))
                .hasMessageContaining("Thiếu lot_transaction");
    }

    private RevalueRows manualReceiptWithoutAllocation() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("lot_transaction", 1001).put("status", 0);
        rows.get("inv_transaction", 101).put("lot_id", 501);
        rows.get("lot_history", 2001).put("site_id", 1).put("warehouse_id", 10);
        return rows;
    }

    @Test
    void recoveredSummaryUsesUniquePostedReceiptEvidenceWithoutCreatingAllocationOrRepairingQuantity() {
        RevalueRows rows = manualReceiptWithoutAllocation();
        new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null));
        assertThat(decimal(rows.get("lot_master", 501), "available")).isEqualByComparingTo("50");
        assertThat(rows.changes()).noneMatch(change -> change.fields().has("quantity")
                || change.fields().has("available") || change.fields().has("on_hand")
                || "lot_transaction".equals(change.table()) && change.id() < 0);
    }

    @ParameterizedTest
    @ValueSource(strings = {"quantity", "warehouse_id", "lot_id", "inv_header_id"})
    void recoveredSummaryRejectsUnprovenReceiptEvidence(String field) {
        RevalueRows rows = manualReceiptWithoutAllocation();
        rows.get("lot_history", 2001).put(field, 999);
        assertThatThrownBy(() -> new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null)))
                .hasMessageContaining("Thiếu lot_transaction");
    }

    @Test
    void recoveredSummaryCountsRepeatedAllocationReferencesOnceWithoutRepairingQuantity() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("lot_transaction", 1002).put("quantity", 15);
        RevalueFixture.allocation(rows, 1008, 102, 2, 501, 10, 5, 100, "", "");
        rows.get("item_site_history", 3002).put("transaction_ids", "[102,102]");

        new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null));

        assertThat(decimal(rows.get("item_site_history", 3002), "available")).isEqualByComparingTo("80");
        assertThat(RevalueRows.text(rows.get("item_site_history", 3002), "transaction_ids")).isEqualTo("[102,102]");
        assertThat(rows.changes()).noneMatch(change -> change.fields().has("quantity")
                || change.fields().has("available") || change.fields().has("on_hand")
                || change.fields().has("transaction_ids"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"reference", "quantity"})
    void recoveredSummaryStillRejectsInvalidMappingOrQuantityWithRepeatedReferences(String fault) {
        RevalueRows rows = RevalueFixture.company();
        rows.get("item_site_history", 3002).put("transaction_ids", "[102,102]");
        if ("reference".equals(fault)) {
            rows.get("item_site_history", 3002).put("transaction_ids", "[102,102,106]");
        } else {
            rows.get("item_site_history", 3002).put("quantity", 21);
        }
        assertThatThrownBy(() -> new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null)))
                .isInstanceOf(InventoryWorkspaceValidationException.class)
                .hasMessageContaining("reference".equals(fault) ? "không thuộc phiếu" : "quantity");
    }

    @Test
    void backdateCountsRepeatedSiteHistoryTransactionOnceAndCoversAllItsAllocations() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("lot_transaction", 1002).put("quantity", 15);
        RevalueFixture.allocation(rows, 1008, 102, 2, 501, 10, 5, 100, "", "");
        rows.get("item_site_history", 3002).put("transaction_ids", "[102,102]");

        new InventoryRevalueCalculator(rows, Set.of(20L)).calculateBackdated(true);

        assertThat(decimal(rows.get("item_site_history", 3002), "available")).isEqualByComparingTo("80");
        assertThat(RevalueRows.text(rows.get("item_site_history", 3002), "transaction_ids")).isEqualTo("[102,102]");
    }

    @Test
    void backdateRejectsHistoryWithAnIdOutsideItsMovement() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("item_site_history", 3002).put("transaction_ids", "[102,102,106]");

        assertThatThrownBy(() -> new InventoryRevalueCalculator(rows, Set.of(20L)).calculateBackdated(true))
                .hasMessageContaining("không thuộc phiếu");
    }

    @Test
    void replayRepairsReceiptHeaderAndAccountingEvenWhenPriceWasEditedDirectlyAfterAnEarlierRun() {
        RevalueRows rows = RevalueFixture.company();
        calculate(rows, RevalueFixture.request("GR-1", 101, "120"));
        // Mô phỏng DB sau run trước; sau đó người vận hành chỉ sửa giá/thành tiền dòng nhập.
        RevalueRows persisted = new RevalueRows();
        for (String table : Set.of("item", "item_site", "item_site_history", "item_warehouse",
                "item_warehouse_history", "lot_master", "lot_history", "inv_header", "inv_transaction",
                "lot_transaction", "inv_accounting", "warehouse_monthly_summary")) {
            rows.all(table).forEach(row -> persisted.add(table, row.deepCopy()));
        }
        persisted.get("inv_transaction", 101).put("unit_cost", 130).put("total_amount", 13000);

        calculate(persisted, RevalueFixture.request("GR-1", 101, null));

        assertThat(decimal(persisted.get("inv_header", 1), "total_amount")).isEqualByComparingTo("13000");
        assertThat(decimal(persisted.get("inv_accounting", 1010), "amount")).isEqualByComparingTo("13000");
        assertThat(decimal(persisted.get("inv_accounting", 1011), "amount")).isEqualByComparingTo("13000");
        assertThat(decimal(persisted.get("inv_transaction", 106), "total_amount")).isEqualByComparingTo("1475");
    }

    @Test
    void rootBackdateRepricesIssuesAdjustmentTransferAllLaterPeriodsAndAccounting() {
        RevalueRows rows = RevalueFixture.company();
        ObjectNode originalWarehouse = rows.get("item_warehouse", 301).deepCopy();
        InventoryRevalueCalculator.Calculation result = calculate(rows, RevalueFixture.request("GR-1", 101, "120"));

        assertThat(decimal(rows.get("inv_transaction", 101), "total_amount")).isEqualByComparingTo("12000");
        assertThat(decimal(rows.get("inv_transaction", 102), "total_amount")).isEqualByComparingTo("2400");
        assertThat(decimal(rows.get("inv_transaction", 103), "total_amount")).isEqualByComparingTo("2400");
        assertThat(decimal(rows.get("inv_transaction", 104), "total_amount")).isEqualByComparingTo("600");
        assertThat(decimal(rows.get("inv_transaction", 105), "total_amount")).isEqualByComparingTo("5000");
        assertThat(decimal(rows.get("inv_transaction", 106), "total_amount")).isEqualByComparingTo("1400");
        assertThat(decimal(rows.get("item_site", 200), "average_cost")).isEqualByComparingTo("140");
        assertThat(decimal(rows.get("item_site", 200), "standard_cost")).isEqualByComparingTo("19");
        assertThat(decimal(rows.get("lot_transaction", 1004), "unit_cost_at_time")).isEqualByComparingTo("120");
        assertThat(decimal(rows.get("inv_accounting", 1060), "amount")).isEqualByComparingTo("1400");
        assertThat(decimal(rows.get("inv_header", 6), "total_amount")).isEqualByComparingTo("1400");
        assertThat(rows.get("item_warehouse", 301)).isEqualTo(originalWarehouse);
        assertThat(RevalueRows.object(rows.get("lot_history", 2002).get("old_data")).path("audit").asText()).isEqualTo("keep");
        assertThat(result.movements()).isEqualTo(7);
        assertThat(result.pricingScope()).isEqualTo("COMPANY");
    }

    @Test
    void repeatedCorrectionOnMiddleReceiptUsesCurrentInputsAndDoesNotReapplyOldDelta() {
        RevalueRows rows = RevalueFixture.company();
        calculate(rows, RevalueFixture.request("GR-1", 101, "120"));
        calculate(rows, RevalueFixture.request("GR-2", 105, "220"));

        assertThat(decimal(rows.get("inv_transaction", 101), "unit_cost")).isEqualByComparingTo("120");
        assertThat(decimal(rows.get("item_site", 200), "average_cost")).isEqualByComparingTo("145");
        assertThat(decimal(rows.get("inv_transaction", 106), "total_amount")).isEqualByComparingTo("1450");
    }

    @ParameterizedTest
    @ValueSource(strings = {"GI-1", "ADJ-1", "TR-1", "GI-2"})
    void anyDerivedRootMayReplayDespiteExistingDownstream(String code) {
        RevalueRows rows = RevalueFixture.company();
        long transaction = switch (code) { case "GI-1" -> 102; case "ADJ-1" -> 104; case "TR-1" -> 103; default -> 106; };
        calculate(rows, RevalueFixture.request(code, transaction, null));
        assertThat(decimal(rows.get("item_site", 200), "average_cost")).isEqualByComparingTo("125");
    }

    @Test
    void missingLayerOrHistoryFailsWithDetailedSourceAndNeverChangesQuantity() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("lot_history", 2002).put("status", 0);
        assertThatThrownBy(() -> calculate(rows, RevalueFixture.request("GR-1", 101, "120")))
                .isInstanceOf(InventoryWorkspaceValidationException.class).hasMessageContaining("Thiếu history");
        assertThat(decimal(rows.get("lot_master", 501), "available")).isEqualByComparingTo("50");
    }

    @Test
    void refusesArbitraryManualPriceOnWacIssue() {
        assertThatThrownBy(() -> calculate(RevalueFixture.company(), RevalueFixture.request("GI-1", 102, "99")))
                .isInstanceOf(InventoryWorkspaceValidationException.class).hasMessageContaining("GI-1").hasMessageContaining("WAC");
    }

    @Test
    void staleRootVersionIsRejectedBeforeReplay() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_header", 1).put("version", 4);
        assertThatThrownBy(() -> calculate(rows, RevalueFixture.request("GR-1", 101, "120")))
                .hasMessageContaining("Version");
        assertThat(rows.changes()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1", "1.1234567"})
    void invalidSourcePriceIsRejected(String price) {
        assertThatThrownBy(() -> calculate(RevalueFixture.company(), RevalueFixture.request("GR-1", 101, price)))
                .hasMessageContaining("newUnitCost");
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR-PO", "GR-PROD"})
    void externalReceiptPriceCanBeCorrectedLocallyAndReplaysTheFullChain(String type) {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_header", 1).put("trans_type", type);
        calculate(rows, RevalueFixture.request("GR-1", 101, "120"));
        assertThat(decimal(rows.get("inv_transaction", 101), "total_amount")).isEqualByComparingTo("12000");
        assertThat(decimal(rows.get("inv_transaction", 106), "total_amount")).isEqualByComparingTo("1400");
    }

    @ParameterizedTest
    @ValueSource(strings = {"GR", "GR-PO", "GR-PROD"})
    void receiptPriceZeroIsARealInputAndFutureCorrectionRevaluesDownstream(String type) {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_header", 1).put("trans_type", type);
        calculate(rows, RevalueFixture.request("GR-1", 101, "0"));
        assertThat(decimal(rows.get("inv_transaction", 102), "total_amount")).isZero();
        assertThat(decimal(rows.get("lot_transaction", 1001), "unit_cost")).isZero();
        assertThat(decimal(rows.get("inv_transaction", 106), "total_amount")).isEqualByComparingTo("500");

        // Nguồn sau đó có giá thật; replay lại từ đầu không giữ giá 0 cũ ở lot_transaction/history.
        calculate(rows, RevalueFixture.request("GR-1", 101, "120"));
        assertThat(decimal(rows.get("inv_transaction", 102), "total_amount")).isEqualByComparingTo("2400");
        assertThat(decimal(rows.get("inv_transaction", 106), "total_amount")).isEqualByComparingTo("1400");
    }

    @Test
    void sourceUnitCostZeroDoesNotOverrideNewReceiptAmount() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("lot_transaction", 1001).put("unit_cost", 0);
        calculate(rows, RevalueFixture.request("GR-1", 101, "120"));
        assertThat(decimal(rows.get("lot_transaction", 1001), "unit_cost")).isEqualByComparingTo("120");
    }

    @Test
    void accountingManyLegsCannotMultiplyTransactionAmount() {
        RevalueRows rows = RevalueFixture.company();
        RevalueFixture.add(rows, "inv_accounting", RevalueFixture.row("id", 9999, "inv_transaction_id", 102,
                "type", "DEBIT", "accounting", "632", "amount", 50));
        assertThatThrownBy(() -> calculate(rows, RevalueFixture.request("GR-1", 101, "120")))
                .hasMessageContaining("GI-1").hasMessageContaining("Nợ/Có");
    }

    @Test
    void sameSiteTransferWithoutAccountingStillReplaysInventoryAndHeaderMoney() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_accounting", 1030).put("status", 0);
        rows.get("inv_accounting", 1031).put("status", 0);

        calculate(rows, RevalueFixture.request("GR-1", 101, "120"));

        assertThat(decimal(rows.get("inv_header", 3), "total_amount")).isEqualByComparingTo("2400");
        assertThat(rows.changes()).noneMatch(change -> "inv_accounting".equals(change.table())
                && (change.id() == 1030 || change.id() == 1031));
    }

    @Test
    void crossSiteTransferWithoutAccountingRemainsBlocked() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_accounting", 1030).put("status", 0);
        rows.get("inv_accounting", 1031).put("status", 0);
        rows.get("lot_transaction", 1004).put("site_id", 2);
        rows.get("lot_master", 502).put("site_id", 2);
        rows.get("item_warehouse", 302).put("site_id", 2);
        rows.get("lot_transaction", 1005).put("site_id", 2);
        rows.get("item_warehouse_history", 4004).put("site_id", 2);
        rows.get("item_warehouse_history", 4005).put("site_id", 2);

        assertThatThrownBy(() -> calculate(rows, RevalueFixture.request("GR-1", 101, "120")))
                .hasMessageContaining("TR-1").hasMessageContaining("Nợ/Có");
    }

    @Test
    void recoveryReconcilesPeriodAccountingToSavedAmountWithoutChangingPeriodPricesOrLotCosts() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_transaction", 102).put("pricing_method", "AVERAGE_PERIOD");
        rows.get("inv_accounting", 1020).put("amount", new BigDecimal("1999.999518"));
        rows.get("inv_accounting", 1021).put("amount", new BigDecimal("1999.999518"));
        rows.get("inv_accounting", 1020).put("lot_transaction_id", 1002);
        rows.get("inv_accounting", 1021).put("lot_transaction_id", 1002);

        new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null));

        assertThat(decimal(rows.get("inv_accounting", 1020), "amount")).isEqualByComparingTo("2000");
        assertThat(decimal(rows.get("inv_accounting", 1021), "amount")).isEqualByComparingTo("2000");
        assertThat(rows.changes().stream().filter(change -> "inv_transaction".equals(change.table())
                && change.id() == 102).map(change -> change.fields().toString()))
                .noneMatch(fields -> fields.contains("unit_cost") || fields.contains("total_amount"));
        assertThat(rows.changes()).noneMatch(change -> "lot_transaction".equals(change.table()) && change.id() == 1002);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "1"})
    void zeroCogsPairIsPreservedButNonzeroSeparateBasisIsBlocked(String amount) {
        RevalueRows rows = RevalueFixture.company();
        RevalueFixture.add(rows, "inv_accounting", RevalueFixture.row("id", 9010, "inv_transaction_id", 104,
                "type", "DEBIT", "accounting", "3318", "ref_type", "COGS", "amount", new BigDecimal(amount)));
        RevalueFixture.add(rows, "inv_accounting", RevalueFixture.row("id", 9011, "inv_transaction_id", 104,
                "type", "CREDIT", "accounting", "632", "ref_type", "COGS", "amount", new BigDecimal(amount)));
        if ("1".equals(amount)) {
            assertThatThrownBy(() -> calculate(rows, RevalueFixture.request("GR-1", 101, "120")))
                    .hasMessageContaining("COGS");
        } else {
            calculate(rows, RevalueFixture.request("GR-1", 101, "120"));
            assertThat(decimal(rows.get("inv_accounting", 1040), "amount")).isEqualByComparingTo("600");
            assertThat(rows.changes()).noneMatch(change -> change.id() == 9010 || change.id() == 9011);
        }
    }

    @Test
    void incompleteZeroCogsPairIsBlocked() {
        RevalueRows rows = RevalueFixture.company();
        RevalueFixture.add(rows, "inv_accounting", RevalueFixture.row("id", 9010, "inv_transaction_id", 104,
                "type", "DEBIT", "accounting", "3318", "ref_type", "COGS", "amount", 0));
        assertThatThrownBy(() -> calculate(rows, RevalueFixture.request("GR-1", 101, "120")))
                .hasMessageContaining("COGS");
    }

    @ParameterizedTest
    @ValueSource(strings = {"-1000", "-999"})
    void backdatePreservesBalancedExplicitAdjustmentCogsAndRejectsAnUnbalancedPair(String creditAmount) {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_accounting", 1040).put("amount", 450);
        rows.get("inv_accounting", 1041).put("amount", 450);
        RevalueFixture.add(rows, "inv_accounting", RevalueFixture.row("id", 9010, "inv_transaction_id", 104,
                "type", "DEBIT", "accounting", "632", "ref_type", "COGS", "amount", -1000));
        RevalueFixture.add(rows, "inv_accounting", RevalueFixture.row("id", 9011, "inv_transaction_id", 104,
                "type", "CREDIT", "accounting", "3318", "ref_type", "COGS", "amount", new BigDecimal(creditAmount)));
        InventoryRevalueCalculator calculator = new InventoryRevalueCalculator(rows, Set.of(20L));
        if ("-1000".equals(creditAmount)) {
            calculator.calculateBackdated(true);
            assertThat(decimal(rows.get("inv_accounting", 1040), "amount")).isEqualByComparingTo("500");
            assertThat(rows.changes()).noneMatch(change -> change.id() == 9010 || change.id() == 9011);
        } else {
            assertThatThrownBy(() -> calculator.calculateBackdated(true)).hasMessageContaining("COGS");
        }
    }

    @Test
    void periodicAccountingCannotReferenceAnotherTransactionsLotMovement() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_transaction", 102).put("pricing_method", "AVERAGE_PERIOD");
        rows.get("inv_accounting", 1020).put("lot_transaction_id", 1001);
        assertThatThrownBy(() -> new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null)))
                .hasMessageContaining("movement lô ngoài dòng");
    }

    @Test
    void periodicZeroPriceKeepsMultipleZeroAccountingDimensions() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_transaction", 102).put("pricing_method", "AVERAGE_PERIOD").put("unit_cost", 0).put("total_amount", 0);
        rows.get("inv_accounting", 1020).put("amount", 0);
        rows.get("inv_accounting", 1021).put("amount", 0);
        RevalueFixture.add(rows, "inv_accounting", RevalueFixture.row("id", 9999, "inv_transaction_id", 102,
                "type", "DEBIT", "accounting", "632", "amount", 0));
        new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null));
        assertThat(rows.changes()).noneMatch(change -> "inv_accounting".equals(change.table())
                && Set.of(1020L, 1021L, 9999L).contains(change.id()));
    }

    @Test
    void periodicAllocationUsesHistoricalRatiosAndRejectsMixedLotAndLineDimensions() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_transaction", 102).put("pricing_method", "AVERAGE_PERIOD");
        rows.get("inv_accounting", 1020).put("amount", 1000).put("lot_transaction_id", 1002);
        rows.get("inv_accounting", 1021).put("amount", new BigDecimal("1999.999"));
        RevalueFixture.add(rows, "inv_accounting", RevalueFixture.row("id", 9999, "inv_transaction_id", 102,
                "type", "DEBIT", "accounting", "632", "amount", new BigDecimal("999.999")));
        assertThatThrownBy(() -> new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null)))
                .hasMessageContaining("Trộn row kế toán");

        rows.get("inv_accounting", 9999).put("lot_transaction_id", 1002);
        new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null));
        assertThat(decimal(rows.get("inv_accounting", 1020), "amount")
                .add(decimal(rows.get("inv_accounting", 9999), "amount"))).isEqualByComparingTo("2000");
    }

    @Test
    void periodicSmallAmountCannotProduceANegativeRoundingRemainder() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_transaction", 102).put("pricing_method", "AVERAGE_PERIOD")
                .put("total_amount", new BigDecimal("0.000002"));
        rows.get("inv_accounting", 1020).put("amount", 1);
        rows.get("inv_accounting", 1021).put("amount", 4);
        for (long id : Set.of(9001L, 9002L, 9003L)) {
            RevalueFixture.add(rows, "inv_accounting", RevalueFixture.row("id", id, "inv_transaction_id", 102,
                    "type", "DEBIT", "accounting", "632", "amount", 1));
        }
        assertThatThrownBy(() -> new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculateRecoveredDocuments(RevalueFixture.request("GR-1", 101, null)))
                .hasMessageContaining("phân bổ vượt tiền dòng");
        assertThat(rows.all("inv_accounting")).allMatch(row -> decimal(row, "amount").signum() >= 0);
    }
    private InventoryRevalueCalculator.Calculation calculate(RevalueRows rows, InventoryRevalueRequest request) {
        return new InventoryRevalueCalculator(rows, Set.of(20L)).calculate(request);
    }
}
