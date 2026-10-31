package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;

import static com.xdp.inv.migrate.service.revalue.RevalueFixture.add;
import static com.xdp.inv.migrate.service.revalue.RevalueFixture.row;
import static org.assertj.core.api.Assertions.assertThat;

/** Nhiều dòng chung một header để bắt đường ghép history O(n²), không chỉ benchmark mỗi phiếu một dòng. */
class InventoryRevaluePerformanceTest {

    @Test
    void twoThousandReceiptLinesInOneHeaderUseIndexedHistoryAndPreserveIndependentInputs() throws Exception {
        int count = 2000;
        RevalueRows rows = new RevalueRows();
        add(rows, "item", row("id", 20, "code", "ITEM", "unit", "EA"));
        add(rows, "item_site", row("id", 200, "item_id", 20, "site_id", 0, "available", count,
                "average_cost", 100, "last_cost", 100, "standard_cost", 19));
        add(rows, "item_warehouse", row("id", 301, "item_id", 20, "site_id", 1, "warehouse_id", 10,
                "on_hand", count, "available", count, "allocated", 0));
        RevalueFixture.header(rows, 1, "GR-BULK", "GR", "2026-10-01", count * 100);
        for (int i = 0; i < count; i++) {
            long line = 10000L + i;
            long lot = 20000L + i;
            add(rows, "inv_transaction", row("id", line, "inv_header_id", 1, "item_id", 20, "site_id", 1,
                    "warehouse_id", 10, "quantity", 1, "unit", "EA", "pricing_method", "MOVING_AVERAGE",
                    "unit_cost", 100, "total_amount", 100));
            add(rows, "lot_master", row("id", lot, "item_id", 20, "site_id", 1, "warehouse_id", 10,
                    "available", 1, "unit_cost", 100, "total_amount", 100, "unit", "EA"));
            add(rows, "lot_transaction", row("id", 30000L + i, "inv_header_id", 1, "inv_transaction_id", line,
                    "lot_id", lot, "item_id", 20, "site_id", 1, "warehouse_id", 10, "unit", "EA",
                    "quantity", 1, "unit_cost", 100, "unit_cost_at_time", 100));
            add(rows, "lot_history", row("id", 40000L + i, "inv_header_id", 1, "inv_transaction_id", line,
                    "lot_id", lot, "quantity", 1, "available", 1, "command", "INCREASE", "unit_cost", 100, "total_amount", 100));
            add(rows, "item_site_history", row("id", 50000L + i, "inv_header_id", 1, "item_site_id", 200,
                    "item_id", 20, "site_id", 0, "quantity", 1, "available", i + 1, "command", "INCREASE",
                    "transaction_ids", "[" + line + "]", "average_cost", 100, "last_cost", 100));
            add(rows, "item_warehouse_history", row("id", 60000L + i, "inv_header_id", 1, "inv_transaction_id", line,
                    "item_id", 20, "site_id", 1, "warehouse_id", 10, "quantity", 1, "on_hand", i + 1,
                    "available", i + 1, "allocated", 0, "command", "INCREASE"));
            add(rows, "inv_accounting", row("id", 70000L + i * 2, "inv_transaction_id", line,
                    "type", "DEBIT", "accounting", "156", "amount", 100));
            add(rows, "inv_accounting", row("id", 70001L + i * 2, "inv_transaction_id", line,
                    "type", "CREDIT", "accounting", "331", "amount", 100));
        }
        long started = System.nanoTime();
        InventoryRevalueCalculator.Calculation result = new InventoryRevalueCalculator(rows, Set.of(20L))
                .calculate(RevalueFixture.request("GR-BULK", 10000, "120"));
        long elapsed = (System.nanoTime() - started) / 1_000_000;
        assertThat(result.movements()).isEqualTo(count);
        assertThat(RevalueRows.decimal(rows.get("inv_header", 1), "total_amount")).isEqualByComparingTo("200020");
        assertThat(RevalueRows.decimal(rows.get("item_site", 200), "average_cost")).isEqualByComparingTo("100.01");
        assertThat(RevalueRows.decimal(rows.get("inv_transaction", 11999), "unit_cost")).isEqualByComparingTo("100");
        String report = System.getenv("REVALUE_BENCHMARK_REPORT");
        if (report != null) {
            ObjectNode evidence = RevalueRows.JSON.createObjectNode().put("movementCount", count)
                    .put("headers", 1).put("elapsedMs", elapsed).put("calculatorIoCalls", 0)
                    .put("scope", "calculator/history/projection in-memory; not an end-to-end DB throughput claim");
            Files.writeString(Path.of(report), evidence.toPrettyString());
        }
    }
}
