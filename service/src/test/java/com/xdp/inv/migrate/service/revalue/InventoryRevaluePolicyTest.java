package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.handler.sync_calculation.common.WacCalculator;
import com.xdp.inv.migrate.service.revalue.InventoryRevalueCalculator.Event;
import com.xdp.inv.migrate.service.revalue.InventoryRevalueCalculator.Valuation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.xdp.inv.migrate.service.revalue.RevalueRows.decimal;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.number;
import static com.xdp.inv.migrate.service.revalue.RevalueFixture.request;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InventoryRevaluePolicyTest {

    @ParameterizedTest
    @ValueSource(strings = {"LOT", "FIFO", "LIFO", "FEFO", "STANDARD_COST"})
    void layerMethodsKeepSelectedLotsAndStandardSnapshots(String method) {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_transaction", 106).put("pricing_method", method);
        calculate(rows, "GR-1", 101, "120");
        assertThat(decimal(rows.get("inv_transaction", 106), "total_amount")).isEqualByComparingTo("1200");
        assertThat(decimal(rows.get("inv_transaction", 106), "standard_cost")).isEqualByComparingTo("19");
        assertThat(number(rows.get("lot_transaction", 1007), "lot_id")).isEqualTo(501);
    }

    @ParameterizedTest
    @ValueSource(strings = {"90", "120", "150"})
    void manualPriceIsPreservedAndSignedVarianceUsesRevaluedLayer(String price) {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_transaction", 106).put("pricing_method", "MANUAL_SPECIFIC_COST");
        rows.get("lot_transaction", 1007).put("unit_cost", new BigDecimal(price));
        calculate(rows, "GR-1", 101, "120");
        BigDecimal amount = new BigDecimal(price).multiply(BigDecimal.TEN);
        assertThat(decimal(rows.get("inv_transaction", 106), "total_amount")).isEqualByComparingTo(amount);
        assertThat(decimal(rows.get("inv_transaction", 106), "cost_variance_amount"))
                .isEqualByComparingTo(amount.subtract(new BigDecimal("1200")));
        assertThat(decimal(rows.get("lot_transaction", 1007), "unit_cost_at_time")).isEqualByComparingTo("120");
    }

    @Test
    void correctingManualRootReplacesOnlyAllowedInputAndKeepsBaseInventoryCost() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_transaction", 106).put("pricing_method", "MANUAL_SPECIFIC_COST");
        calculate(rows, "GI-2", 106, "170");
        assertThat(decimal(rows.get("inv_transaction", 106), "total_amount")).isEqualByComparingTo("1700");
        assertThat(decimal(rows.get("inv_transaction", 106), "cost_variance_amount")).isEqualByComparingTo("700");
        assertThat(decimal(rows.get("lot_master", 501), "unit_cost")).isEqualByComparingTo("100");
    }

    @Test
    void manualMethodCannotAllowPriceInputOnOneTransferSide() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_transaction", 103).put("pricing_method", "MANUAL_SPECIFIC_COST");
        assertThatThrownBy(() -> calculate(rows, "TR-1", 103, "170"))
                .hasMessageContaining("không nhập giá tay thay WAC hoặc sửa một vế điều chuyển");
    }

    @Test
    void closingAllStockAtLayerCostCannotEraseTheRemainingWacBridge() {
        RevalueRows rows = RevalueFixture.company();
        RevalueFixture.header(rows, 7, "GI-EMPTY", "GI", "2026-08-11", 12800);
        RevalueFixture.line(rows, 107, 7, 90, 100, 9000, 10);
        rows.get("inv_transaction", 107).put("pricing_method", "LOT");
        RevalueFixture.allocation(rows, 1008, 107, 7, 501, 10, 50, 120, "", "");
        RevalueFixture.allocation(rows, 1009, 107, 7, 502, 11, 15, 120, "", "");
        RevalueFixture.allocation(rows, 1010, 107, 7, 503, 10, 25, 200, "", "");
        assertThatThrownBy(() -> calculate(rows, "GR-1", 101, "120"))
                .hasMessageContaining("hết lượng nhưng tiền movement");
    }

    @Test
    void supplierReturnUsesOriginalLayerRatherThanCurrentWac() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_header", 6).put("trans_type", "GI-RET");
        calculate(rows, "GR-1", 101, "120");
        assertThat(decimal(rows.get("inv_transaction", 106), "total_amount")).isEqualByComparingTo("1200");
        assertThat(decimal(rows.get("item_site", 200), "average_cost"))
                .isEqualByComparingTo(new BigDecimal("142.222222"));
    }

    @Test
    void missingPricingSnapshotDoesNotSilentlyReadCurrentItemMethod() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_transaction", 106).remove("pricing_method");
        rows.get("item", 20).put("pricing_method", "MOVING_AVERAGE");
        assertThatThrownBy(() -> calculate(rows, "GR-1", 101, "120")).hasMessageContaining("snapshot pricing_method");
    }

    @Test
    void periodicMethodUsesExplicitUnsupportedGateInsteadOfRealtimeAverage() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_transaction", 106).put("pricing_method", "AVERAGE_PERIOD");
        assertThatThrownBy(() -> calculate(rows, "GR-1", 101, "120")).hasMessageContaining("AVERAGE_PERIOD");
    }

    @Test
    void subSixDecimalQuantityDifferenceIsNeverRoundedAway() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("item_warehouse", 301).put("on_hand", new BigDecimal("75.0000001"));
        assertThatThrownBy(() -> calculate(rows, "GR-1", 101, "120")).hasMessageContaining("lượng replay");
    }

    @Test
    void checkpointCannotLoseSubSixDecimalMovementQuantityThroughDatabaseRounding() {
        RevalueRows rows = RevalueFixture.company();
        BigDecimal quantity = new BigDecimal("0.0000001");
        BigDecimal amount = new BigDecimal("0.00001");
        WacCalculator.State before = WacCalculator.opening(BigDecimal.ZERO, BigDecimal.ZERO);
        WacCalculator.State after = WacCalculator.increaseAmount(before, quantity, amount);
        Event event = new Event(1, 101, 1001, 501, 200, "INCREASE", quantity,
                new BigDecimal("100"), amount, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                quantity, before, after, BigDecimal.ZERO, new BigDecimal("100"));
        RevalueMonthlyProjection projection = new RevalueMonthlyProjection(rows,
                Map.of(1L, rows.get("inv_header", 1)), List.of(event), Map.of(101L, new Valuation(quantity, amount, amount)));
        assertThatThrownBy(projection::refresh).hasMessageContaining("vượt 6 chữ số lẻ");
        assertThat(rows.all("warehouse_monthly_summary")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void onlyRecoveryRebuildsExistingMonthlyQuantitiesFromTheLedger(boolean recovery) {
        RevalueRows rows = RevalueFixture.company();
        ObjectNode checkpoint = RevalueFixture.row("id", 900, "item_id", 20, "site_id", 1,
                "warehouse_id", 10, "month_date", "2026-06-01", "unit", "EA",
                "opening_qty", 999, "import_qty", 999, "export_qty", 999, "closing_qty", 999,
                "opening_amount", 999, "import_amount", 999, "export_amount", 999, "closing_amount", 999);
        rows.add("warehouse_monthly_summary", checkpoint);
        InventoryRevalueCalculator calculator = new InventoryRevalueCalculator(rows, Set.of(20L));
        if (!recovery) {
            assertThatThrownBy(() -> calculator.calculate(request("GR-1", 101, "120")))
                    .hasMessageContaining("opening_qty");
            assertThat(decimal(checkpoint, "opening_qty")).isEqualByComparingTo("999");
            return;
        }

        calculator.calculateWacPlan(request("GR-1", 101, "120"));

        assertThat(decimal(checkpoint, "opening_qty")).isEqualByComparingTo("0");
        assertThat(decimal(checkpoint, "import_qty")).isEqualByComparingTo("100");
        assertThat(decimal(checkpoint, "export_qty")).isEqualByComparingTo("40");
        assertThat(decimal(checkpoint, "closing_qty")).isEqualByComparingTo("60");
        assertThat(decimal(checkpoint, "closing_amount")).isEqualByComparingTo("7200");
        assertThat(rows.changes()).anySatisfy(change -> {
            assertThat(change.table()).isEqualTo("warehouse_monthly_summary");
            assertThat(change.id()).isEqualTo(900);
            assertThat(change.before().path("closing_qty").decimalValue()).isEqualByComparingTo("999");
            assertThat(change.fields().path("closing_qty").decimalValue()).isEqualByComparingTo("60");
        });
    }

    @Test
    void warehouseCheckpointUsesItsOwnMonthlyAverageWhileSiteIssueRetainsItsValue() {
        RevalueRows rows = RevalueFixture.company();
        BigDecimal five = new BigDecimal("5");
        BigDecimal two = new BigDecimal("2");
        BigDecimal issueValue = new BigDecimal("9272.727272");
        BigDecimal zero = BigDecimal.ZERO;
        rows.get("inv_transaction", 102).put("total_amount", issueValue);
        WacCalculator.State site = WacCalculator.opening(BigDecimal.TEN, new BigDecimal("46363.63636"));
        Event receipt = new Event(1, 101, 1001, 501, 200, "INCREASE", five, zero, zero, zero, zero, zero, five,
                site, site, zero, zero);
        Event issue = new Event(2, 102, 1002, 501, 200, "DECREASE", two, zero, zero, five, zero, zero,
                new BigDecimal("3"), site, site, zero, zero);
        RevalueMonthlyProjection projection = new RevalueMonthlyProjection(rows,
                Map.of(1L, rows.get("inv_header", 1), 2L, rows.get("inv_header", 2)), List.of(receipt, issue),
                Map.of(101L, new Valuation(five, zero, zero), 102L, new Valuation(two, issueValue, issueValue)));

        projection.refresh(true);

        ObjectNode checkpoint = rows.all("warehouse_monthly_summary").getFirst();
        assertThat(decimal(checkpoint, "closing_qty")).isEqualByComparingTo("3");
        assertThat(decimal(checkpoint, "export_amount")).isEqualByComparingTo("0");
        assertThat(decimal(checkpoint, "closing_amount")).isEqualByComparingTo("0");
        assertThat(decimal(rows.get("inv_transaction", 102), "total_amount")).isEqualByComparingTo(issueValue);
    }

    @Test
    void exactDepletionDoesNotFailForDecimal128ResidualBelowTheStoredMoneyScale() {
        RevalueRows rows = RevalueFixture.company();
        BigDecimal three = new BigDecimal("3");
        BigDecimal two = new BigDecimal("2");
        BigDecimal zero = BigDecimal.ZERO;
        WacCalculator.State site = WacCalculator.opening(three, two);
        Event receipt = new Event(1, 101, 1001, 501, 200, "INCREASE", three, zero, two, zero, zero, zero, three,
                site, site, zero, zero);
        Event issue = new Event(2, 102, 1002, 501, 200, "DECREASE", three, zero, two, three, zero, two, zero,
                site, site, zero, zero);
        new RevalueMonthlyProjection(rows, Map.of(1L, rows.get("inv_header", 1), 2L, rows.get("inv_header", 2)),
                List.of(receipt, issue), Map.of(101L, new Valuation(three, two, two), 102L, new Valuation(three, two, two)))
                .refresh(true);

        ObjectNode checkpoint = rows.all("warehouse_monthly_summary").getFirst();
        assertThat(decimal(checkpoint, "closing_qty")).isZero();
        assertThat(decimal(checkpoint, "export_amount")).isEqualByComparingTo("2");
        assertThat(decimal(checkpoint, "closing_amount")).isZero();
    }

    @Test
    void adjustmentIncreaseCanBeTheRootAndResetsTheExistingLayerAtItsNewPrice() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_header", 4).put("transaction", "ADJ-IN").put("trans_type", "ADJ-IN");
        rows.get("lot_history", 2005).put("command", "INCREASE").put("available", 25);
        rows.get("item_site_history", 3005).put("command", "INCREASE").put("available", 85);
        rows.get("item_site_history", 3006).put("available", 110);
        rows.get("item_site_history", 3007).put("available", 100);
        rows.get("item_warehouse_history", 4005).put("command", "INCREASE").put("on_hand", 25).put("available", 25);
        rows.get("lot_master", 502).put("available", 25);
        rows.get("item_site", 200).put("available", 100);
        rows.get("item_warehouse", 302).put("on_hand", 25).put("available", 23);

        calculate(rows, "ADJ-1", 104, "150");

        assertThat(decimal(rows.get("inv_transaction", 104), "total_amount")).isEqualByComparingTo("750");
        assertThat(decimal(rows.get("inv_accounting", 1040), "amount")).isEqualByComparingTo("750");
        assertThat(decimal(rows.get("lot_master", 502), "unit_cost")).isEqualByComparingTo("150");
        assertThat(decimal(rows.get("lot_master", 502), "total_amount")).isEqualByComparingTo("3750");
        assertThat(decimal(rows.get("lot_master", 502), "available")).isEqualByComparingTo("25");
    }

    @Test
    void fullyConsumedReceiptStillRevaluesIssueAccountingAndHistory() {
        RevalueRows rows = new RevalueRows();
        RevalueFixture.add(rows, "item", RevalueFixture.row("id", 20, "code", "ITEM", "unit", "EA"));
        RevalueFixture.add(rows, "item_site", RevalueFixture.row("id", 200, "item_id", 20, "site_id", 0,
                "unit", "EA", "available", 0, "average_cost", 0, "last_cost", 100));
        RevalueFixture.header(rows, 1, "GR-SOLD", "GR", "2026-06-01", 10000);
        RevalueFixture.header(rows, 2, "GI-SOLD", "GI", "2026-07-01", 10000);
        RevalueFixture.line(rows, 101, 1, 100, 100, 10000, 10);
        RevalueFixture.line(rows, 102, 2, 100, 100, 10000, 10);
        RevalueFixture.lot(rows, 501, 10, 100, 0);
        RevalueFixture.allocation(rows, 1001, 101, 1, 501, 10, 100, 100, "", "");
        RevalueFixture.allocation(rows, 1002, 102, 2, 501, 10, 100, 100, "", "");
        RevalueFixture.history(rows, 2001, 1, 101, 501, 100, 100, 100, 100, "INCREASE");
        RevalueFixture.history(rows, 2002, 2, 102, 501, 100, 0, 0, 0, "DECREASE");
        RevalueFixture.add(rows, "item_warehouse", RevalueFixture.row("id", 301, "item_id", 20, "site_id", 1,
                "warehouse_id", 10, "on_hand", 0, "allocated", 0, "available", 0));

        calculate(rows, "GR-SOLD", 101, "120");

        assertThat(decimal(rows.get("inv_transaction", 102), "total_amount")).isEqualByComparingTo("12000");
        assertThat(decimal(rows.get("inv_accounting", 1020), "amount")).isEqualByComparingTo("12000");
        assertThat(decimal(rows.get("lot_history", 2002), "total_amount")).isEqualByComparingTo("12000");
        assertThat(decimal(rows.get("lot_master", 501), "total_amount")).isZero();
        assertThat(decimal(rows.get("item_site", 200), "average_cost")).isZero();
    }

    @Test
    void multiCurrencyDoesNotAddUnconvertedAmounts() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_header", 5).put("currency", "USD");
        assertThatThrownBy(() -> calculate(rows, "GR-1", 101, "120")).hasMessageContaining("nhiều tiền tệ");
    }

    @Test
    void dateOrderUsesBusinessDateAndNotCreateDateOrIncreasingId() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_header", 1).put("create_date", "2026-10-29T00:00:00+07:00");
        rows.get("inv_header", 2).put("create_date", "2026-01-01T00:00:00+07:00");
        calculate(rows, "GR-1", 101, "120");
        assertThat(decimal(rows.get("inv_transaction", 102), "unit_cost")).isEqualByComparingTo("120");
    }

    @Test
    void warehouseHoldAndLotExpiryRemainUntouched() {
        RevalueRows rows = RevalueFixture.company();
        ObjectNode warehouse = rows.get("item_warehouse", 301).deepCopy();
        calculate(rows, "GR-1", 101, "120");
        assertThat(rows.get("item_warehouse", 301)).isEqualTo(warehouse);
        assertThat(rows.get("lot_master", 501).path("expired_date").asText()).isEqualTo("2027-01-01");
    }

    @ParameterizedTest
    @CsvSource({"1,1", "-1,1", "-1,4"})
    void sameDayIssueCancellationRunsAfterItsSourceAndKeepsAccountingSign(int sign, int sourceStatus) {
        RevalueRows rows = RevalueFixture.company();
        RevalueFixture.header(rows, 7, "CANCEL-GI-2", "GI", "2026-08-10", 1250);
        rows.get("inv_header", 7).put("ref_type", "DOCUMENT-CANCEL").put("ref_code", "GI-2");
        RevalueFixture.line(rows, 107, 7, 10, 125, 1250, 10);
        rows.get("inv_transaction", 107).put("ref_id", 106);
        rows.get("inv_accounting", 1070).put("amount", 1250 * sign);
        rows.get("inv_accounting", 1071).put("amount", 1250 * sign);
        if (sourceStatus == 4) {
            rows.get("inv_header", 6).put("status", 4).put("canceled", true);
        }
        RevalueFixture.allocation(rows, 1008, 107, 7, 501, 10, 10, 125, "", "");
        RevalueFixture.history(rows, 2008, 7, 107, 501, 10, 60, 100, 125, "INCREASE");
        rows.get("lot_master", 501).put("available", 60);
        rows.get("item_site", 200).put("available", 100);
        rows.get("item_warehouse", 301).put("on_hand", 85).put("available", 78);

        calculate(rows, "GR-1", 101, "120");

        assertThat(decimal(rows.get("inv_transaction", 107), "total_amount")).isEqualByComparingTo("1400");
        assertThat(decimal(rows.get("lot_master", 501), "available")).isEqualByComparingTo("60");
        assertThat(decimal(rows.get("lot_master", 501), "unit_cost")).isEqualByComparingTo("120");
        assertThat(decimal(rows.get("item_site", 200), "average_cost")).isEqualByComparingTo("140");
        assertThat(decimal(rows.get("inv_accounting", 1070), "amount"))
                .isEqualByComparingTo(BigDecimal.valueOf(1400L * sign));
        assertThat(decimal(rows.get("inv_accounting", 1071), "amount"))
                .isEqualByComparingTo(BigDecimal.valueOf(1400L * sign));
    }

    @Test
    void negativeAccountingOnRegularMovementIsNotSilentlyTurnedPositive() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_accounting", 1020).put("amount", -2000);
        rows.get("inv_accounting", 1021).put("amount", -2000);
        assertThatThrownBy(() -> calculate(rows, "GR-1", 101, "120"))
                .hasMessageContaining("Tiền kế toán âm ở phiếu thường");
    }

    @Test
    void noCostAcceptsOnlyZeroAndDoesNotInventMonetaryValue() {
        RevalueRows rows = RevalueFixture.company();
        for (ObjectNode line : rows.all("inv_transaction")) {
            line.put("pricing_method", "NO_COST").put("unit_cost", 0).put("total_amount", 0);
        }
        for (ObjectNode allocation : rows.all("lot_transaction")) {
            allocation.put("unit_cost", 0).put("unit_cost_at_time", 0);
        }
        calculate(rows, "GR-1", 101, "0");
        assertThat(decimal(rows.get("item_site", 200), "average_cost")).isZero();
        assertThat(decimal(rows.get("inv_transaction", 106), "total_amount")).isZero();
    }

    @Test
    void receiptPriceUsesTransactionUnitAndAllocationKeepsItsOriginalUnit() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("inv_transaction", 101).put("quantity", 10).put("unit", "BOX")
                .put("base_quantity", 100).put("base_unit", "EA");
        rows.get("lot_transaction", 1001).put("quantity", 10).put("unit", "BOX");
        calculate(rows, "GR-1", 101, "120");
        assertThat(decimal(rows.get("inv_transaction", 101), "total_amount")).isEqualByComparingTo("1200");
        assertThat(decimal(rows.get("lot_transaction", 1001), "unit_cost")).isEqualByComparingTo("120");
        assertThat(decimal(rows.get("lot_master", 501), "unit_cost")).isEqualByComparingTo("12");
        assertThat(decimal(rows.get("inv_transaction", 106), "total_amount")).isEqualByComparingTo("590");
        assertThat(rows.get("lot_transaction", 1001).path("unit").asText()).isEqualTo("BOX");
    }

    private void calculate(RevalueRows rows, String code, long line, String price) {
        new InventoryRevalueCalculator(rows, Set.of(20L)).calculate(request(code, line, price));
    }
}
