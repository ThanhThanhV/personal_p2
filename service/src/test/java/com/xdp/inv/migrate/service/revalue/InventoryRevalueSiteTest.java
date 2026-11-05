package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static com.xdp.inv.migrate.service.revalue.RevalueRows.decimal;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.id;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.number;
import static com.xdp.inv.migrate.service.revalue.RevalueFixture.add;
import static com.xdp.inv.migrate.service.revalue.RevalueFixture.allocation;
import static com.xdp.inv.migrate.service.revalue.RevalueFixture.header;
import static com.xdp.inv.migrate.service.revalue.RevalueFixture.history;
import static com.xdp.inv.migrate.service.revalue.RevalueFixture.line;
import static com.xdp.inv.migrate.service.revalue.RevalueFixture.lot;
import static com.xdp.inv.migrate.service.revalue.RevalueFixture.request;
import static com.xdp.inv.migrate.service.revalue.RevalueFixture.row;
import static org.assertj.core.api.Assertions.assertThat;

class InventoryRevalueSiteTest {

    @Test
    void multipleTransferPairsUseAllSourceMovementsBeforeTargetsForGroupedHistories() {
        RevalueRows rows = RevalueFixture.company();
        rows.get("lot_transaction", 1003).put("quantity", 8);
        rows.get("lot_transaction", 1004).put("quantity", 8);
        allocation(rows, 1008, 103, 3, 501, 10, 12, 100, "source", "PAIR-2");
        allocation(rows, 1009, 103, 3, 502, 11, 12, 100, "target", "PAIR-2");

        new InventoryRevalueCalculator(rows, Set.of(20L)).calculate(request("GR-1", 101, "120"));

        assertThat(decimal(rows.get("inv_transaction", 103), "total_amount")).isEqualByComparingTo("2400");
        assertThat(decimal(rows.get("item_site_history", 3003), "available")).isEqualByComparingTo("60");
        assertThat(decimal(rows.get("item_site_history", 3004), "available")).isEqualByComparingTo("80");
        assertThat(decimal(rows.get("lot_master", 502), "unit_cost")).isEqualByComparingTo("120");
    }

    static RevalueRows site() {
        RevalueRows rows = new RevalueRows();
        add(rows, "item", row("id", 20, "code", "ITEM", "name", "Hàng kiểm thử", "unit", "EA"));
        add(rows, "config", row("id", 10, "type", "item_site", "config", "{\"type\":\"SITE\"}"));
        add(rows, "item_site", row("id", 200, "item_id", 20, "site_id", 1, "unit", "EA", "available", 80,
                "average_cost", 100, "last_cost", 100, "standard_cost", 19));
        add(rows, "item_site", row("id", 201, "item_id", 20, "site_id", 2, "unit", "EA", "available", 30,
                "average_cost", 150, "last_cost", 200, "standard_cost", 19));
        header(rows, 1, "GR-A", "GR", "2026-06-01", 10000);
        header(rows, 2, "GR-B", "GR", "2026-06-02", 4000);
        header(rows, 3, "TR-AB", "TRANSFER", "2026-07-01", 2000);
        header(rows, 4, "GI-B", "GI", "2026-08-01", 1500);
        line(rows, 101, 1, 100, 100, 10000, 10);
        line(rows, 102, 2, 20, 200, 4000, 11);
        line(rows, 103, 3, 20, 100, 2000, 10);
        line(rows, 104, 4, 10, 150, 1500, 11);
        rows.get("inv_transaction", 102).put("site_id", 2);
        rows.get("inv_transaction", 104).put("site_id", 2);
        lot(rows, 501, 10, 100, 80);
        lot(rows, 502, 11, 200, 20);
        lot(rows, 503, 11, 100, 10);
        rows.get("lot_master", 502).put("site_id", 2);
        rows.get("lot_master", 503).put("site_id", 2);
        allocation(rows, 1001, 101, 1, 501, 10, 100, 100, "", "");
        allocation(rows, 1002, 102, 2, 502, 11, 20, 200, "", "");
        allocation(rows, 1003, 103, 3, 501, 10, 20, 100, "source", "AB");
        allocation(rows, 1004, 103, 3, 503, 11, 20, 100, "target", "AB");
        allocation(rows, 1005, 104, 4, 503, 11, 10, 150, "", "");
        for (ObjectNode allocation : rows.all("lot_transaction")) {
            if (number(allocation, "warehouse_id") == 11) {
                allocation.put("site_id", 2);
            }
        }
        history(rows, 2001, 1, 101, 501, 100, 100, 100, 100, "INCREASE");
        history(rows, 2002, 2, 102, 502, 20, 20, 20, 200, "INCREASE");
        history(rows, 2003, 3, 103, 501, 20, 80, 80, 100, "DECREASE");
        history(rows, 2004, 3, 103, 503, 20, 20, 40, 150, "INCREASE");
        history(rows, 2005, 4, 104, 503, 10, 10, 30, 150, "DECREASE");
        for (ObjectNode history : rows.all("item_site_history")) {
            boolean target = Set.of(3002L, 3004L, 3005L).contains(id(history));
            history.put("site_id", target ? 2 : 1).put("item_site_id", target ? 201 : 200);
        }
        add(rows, "item_warehouse", row("id", 301, "item_id", 20, "site_id", 1, "warehouse_id", 10,
                "on_hand", 80, "allocated", 7, "available", 73));
        add(rows, "item_warehouse", row("id", 302, "item_id", 20, "site_id", 2, "warehouse_id", 11,
                "on_hand", 30, "allocated", 2, "available", 28));
        return rows;
    }

    @Test
    void sourceReceiptFlowsThroughTransferToSiteWithExistingStockAndLaterIssue() {
        RevalueRows rows = site();
        new InventoryRevalueCalculator(rows, Set.of(20L)).calculate(request("GR-A", 101, "120"));

        assertThat(decimal(rows.get("item_site", 200), "average_cost")).isEqualByComparingTo("120");
        assertThat(decimal(rows.get("item_site", 201), "average_cost")).isEqualByComparingTo("160");
        assertThat(decimal(rows.get("inv_transaction", 103), "total_amount")).isEqualByComparingTo("2400");
        assertThat(decimal(rows.get("inv_transaction", 104), "total_amount")).isEqualByComparingTo("1600");
        assertThat(decimal(rows.get("lot_master", 503), "unit_cost")).isEqualByComparingTo("120");
        assertThat(decimal(rows.get("lot_master", 503), "available")).isEqualByComparingTo("10");
        assertThat(rows.all("warehouse_monthly_summary")).anySatisfy(summary -> {
            assertThat(number(summary, "site_id")).isEqualTo(2);
            assertThat(summary.path("month_date").asText()).isEqualTo("2026-10-01");
            assertThat(decimal(summary, "closing_amount")).isEqualByComparingTo("4800");
        });
    }

    @Test
    void sourceWacAndLayerCostRemainSeparateWhenMovingFromMixedCostSite() {
        RevalueRows rows = RevalueFixture.company();
        // COMPANY fixture có WAC=125 ở GI cuối, layer cost=100. Giá lớp lô không bị đổi theo WAC.
        new InventoryRevalueCalculator(rows, Set.of(20L)).calculate(request("GI-2", 106, null));
        assertThat(decimal(rows.get("lot_master", 501), "unit_cost")).isEqualByComparingTo("100");
        assertThat(decimal(rows.get("lot_transaction", 1007), "unit_cost")).isEqualByComparingTo("125");
    }

    @Test
    void laterTransferBackToOriginalSiteCarriesRevaluedLayerAcrossBothHops() {
        RevalueRows rows = site();
        header(rows, 5, "TR-BA", "TRANSFER", "2026-09-01", 500);
        line(rows, 105, 5, 5, 100, 500, 11);
        lot(rows, 504, 10, 100, 5);
        rows.get("lot_master", 503).put("available", 5);
        allocation(rows, 1006, 105, 5, 503, 11, 5, 100, "source", "BA");
        rows.get("lot_transaction", 1006).put("site_id", 2);
        allocation(rows, 1007, 105, 5, 504, 10, 5, 100, "target", "BA");
        history(rows, 2006, 5, 105, 503, 5, 5, 25, 150, "DECREASE");
        history(rows, 2007, 5, 105, 504, 5, 5, 85, 100, "INCREASE");
        rows.get("item_site_history", 3006).put("site_id", 2).put("item_site_id", 201);
        rows.get("item_site_history", 3007).put("site_id", 1).put("item_site_id", 200);
        rows.get("item_site", 200).put("available", 85);
        rows.get("item_site", 201).put("available", 25);
        rows.get("item_warehouse", 301).put("on_hand", 85).put("available", 78);
        rows.get("item_warehouse", 302).put("on_hand", 25).put("available", 23);

        new InventoryRevalueCalculator(rows, Set.of(20L)).calculate(request("GR-A", 101, "120"));

        assertThat(decimal(rows.get("inv_transaction", 105), "total_amount")).isEqualByComparingTo("600");
        assertThat(decimal(rows.get("lot_master", 504), "unit_cost")).isEqualByComparingTo("120");
        assertThat(decimal(rows.get("item_site", 200), "average_cost")).isEqualByComparingTo("120");
        assertThat(decimal(rows.get("item_site", 201), "average_cost")).isEqualByComparingTo("160");
    }
}
