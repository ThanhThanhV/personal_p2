package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest.Document;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest.Line;

import java.math.BigDecimal;
import java.util.List;

/** Chứng từ nhiều kỳ, hai kho, cùng bucket COMPANY; expected tính tay ở F1 của test plan. */
final class RevalueFixture {

    private RevalueFixture() { }

    static RevalueRows company() {
        RevalueRows rows = new RevalueRows();
        add(rows, "site", row("id", 1, "code", "A"));
        add(rows, "warehouse", row("id", 10, "code", "WH-A"));
        add(rows, "warehouse", row("id", 11, "code", "WH-B"));
        add(rows, "item", row("id", 20, "code", "ITEM", "name", "Hàng kiểm thử", "unit", "EA", "stock", true));
        add(rows, "item_site", row("id", 200, "item_id", 20, "site_id", 0, "unit", "EA",
                "available", 90, "average_cost", 125, "last_cost", 200, "standard_cost", 19));
        header(rows, 1, "GR-1", "GR", "2026-06-10", 10000);
        header(rows, 2, "GI-1", "GI", "2026-06-15", 2000);
        header(rows, 3, "TR-1", "TRANSFER", "2026-06-20", 2000);
        header(rows, 4, "ADJ-1", "ADJ-OUT", "2026-07-01", 500);
        header(rows, 5, "GR-2", "GR", "2026-07-10", 5000);
        header(rows, 6, "GI-2", "GI", "2026-08-10", 1250);
        line(rows, 101, 1, 100, 100, 10000, 10);
        line(rows, 102, 2, 20, 100, 2000, 10);
        line(rows, 103, 3, 20, 100, 2000, 10);
        line(rows, 104, 4, 5, 100, 500, 11);
        line(rows, 105, 5, 25, 200, 5000, 10);
        line(rows, 106, 6, 10, 125, 1250, 10);
        lot(rows, 501, 10, 100, 50);
        lot(rows, 502, 11, 100, 15);
        lot(rows, 503, 10, 200, 25);
        allocation(rows, 1001, 101, 1, 501, 10, 100, 100, "", "");
        allocation(rows, 1002, 102, 2, 501, 10, 20, 100, "", "");
        allocation(rows, 1003, 103, 3, 501, 10, 20, 100, "source", "PAIR-1");
        allocation(rows, 1004, 103, 3, 502, 11, 20, 100, "target", "PAIR-1");
        allocation(rows, 1005, 104, 4, 502, 11, 5, 100, "", "");
        allocation(rows, 1006, 105, 5, 503, 10, 25, 200, "", "");
        allocation(rows, 1007, 106, 6, 501, 10, 10, 125, "", "");
        history(rows, 2001, 1, 101, 501, 100, 100, 100, 100, "INCREASE");
        history(rows, 2002, 2, 102, 501, 20, 80, 80, 100, "DECREASE");
        history(rows, 2003, 3, 103, 501, 20, 60, 60, 100, "DECREASE");
        history(rows, 2004, 3, 103, 502, 20, 20, 80, 100, "INCREASE");
        history(rows, 2005, 4, 104, 502, 5, 15, 75, 100, "DECREASE");
        history(rows, 2006, 5, 105, 503, 25, 25, 100, 125, "INCREASE");
        history(rows, 2007, 6, 106, 501, 10, 50, 90, 125, "DECREASE");
        add(rows, "item_warehouse", row("id", 301, "item_id", 20, "site_id", 1, "warehouse_id", 10,
                "on_hand", 75, "allocated", 7, "available", 68));
        add(rows, "item_warehouse", row("id", 302, "item_id", 20, "site_id", 1, "warehouse_id", 11,
                "on_hand", 15, "allocated", 2, "available", 13));
        return rows;
    }

    static RevalueRows neutralIssuePair() {
        RevalueRows rows = RevalueFixture.company();
        RevalueFixture.header(rows, 7, "GI-CANCELLED", "GI", "2026-08-20", 10000);
        rows.get("inv_header", 7).put("canceled", true);
        RevalueFixture.header(rows, 8, "REV-GI", "GI", "2026-08-20", 10000);
        rows.get("inv_header", 8).put("ref_type", "DOCUMENT-CANCEL").put("ref_code", "GI-CANCELLED");
        RevalueFixture.line(rows, 107, 7, 100, 100, 10000, 10);
        RevalueFixture.line(rows, 108, 8, 100, 100, 10000, 10);
        rows.get("inv_transaction", 108).put("ref_id", 107);
        rows.get("inv_accounting", 1080).put("amount", -10000);
        rows.get("inv_accounting", 1081).put("amount", -10000);
        RevalueFixture.allocation(rows, 1008, 107, 7, 501, 10, 100, 100, "", "");
        RevalueFixture.allocation(rows, 1009, 108, 8, 501, 10, 100, 100, "", "");
        RevalueFixture.history(rows, 2008, 8, 108, 501, 100, 150, 190, 125, "INCREASE");
        RevalueFixture.history(rows, 2009, 7, 107, 501, 100, 50, 90, 125, "DECREASE");
        return rows;
    }


    static InventoryRevalueRequest request(String code, long transaction, String newPrice) {
        Line line = new Line();
        line.setTransactionId(transaction);
        line.setExpectedVersion(0L);
        if (newPrice != null) {
            line.setNewUnitCost(new BigDecimal(newPrice));
        }
        Document document = new Document();
        document.setCode(code);
        document.setExpectedVersion(0L);
        document.setAction(newPrice == null ? "REPLAY_DERIVED_COST" : "CORRECT_SOURCE_COST");
        document.setItems(List.of(line));
        InventoryRevalueRequest request = new InventoryRevalueRequest();
        request.setKey("hieuboy");
        request.setReason("Đối soát kiểm thử");
        request.setDocuments(List.of(document));
        return request;
    }

    static ObjectNode row(Object... fields) {
        ObjectNode node = RevalueRows.JSON.createObjectNode().put("company_id", 137).put("status", 1)
                .put("version", 0).put("data", "{}").put("old_data", "{}");
        for (int i = 0; i < fields.length; i += 2) {
            node.set((String) fields[i], RevalueRows.JSON.valueToTree(fields[i + 1]));
        }
        return node;
    }

    static void add(RevalueRows rows, String table, ObjectNode row) {
        rows.add(table, row);
    }

    static void header(RevalueRows rows, long id, String code, String type, String date, int total) {
        add(rows, "inv_header", row("id", id, "code", code, "transaction", type, "trans_type", type,
                "application", "scm-inv-service", "trans_date", date + "T00:00:00+07:00", "currency", "VND",
                "total_amount", total));
    }

    static void line(RevalueRows rows, long id, long header, int quantity, int cost, int amount, int warehouse) {
        add(rows, "inv_transaction", row("id", id, "inv_header_id", header, "item_id", 20,
                "site_id", 1, "warehouse_id", warehouse, "unit", "EA", "base_unit", "EA", "quantity", quantity,
                "base_quantity", quantity, "unit_cost", cost, "total_amount", amount,
                "pricing_method", "MOVING_AVERAGE", "standard_cost", 19));
        add(rows, "inv_accounting", row("id", id * 10, "inv_transaction_id", id, "type", "DEBIT", "accounting", "156",
                "amount", amount, "coa_id", 1, "sob_id", 2));
        add(rows, "inv_accounting", row("id", id * 10 + 1, "inv_transaction_id", id, "type", "CREDIT", "accounting", "331",
                "amount", amount, "coa_id", 1, "sob_id", 2));
    }

    static void lot(RevalueRows rows, long id, int warehouse, int cost, int available) {
        add(rows, "lot_master", row("id", id, "item_id", 20, "site_id", 1, "warehouse_id", warehouse,
                "unit", "EA", "unit_cost", cost, "available", available, "total_amount", cost * available,
                "code", "LOT" + id, "expired_date", "2027-01-01"));
    }

    static void allocation(RevalueRows rows, long id, long tx, long header, long lot, int warehouse,
                                   int qty, int cost, String side, String pair) {
        add(rows, "lot_transaction", row("id", id, "inv_transaction_id", tx, "inv_header_id", header,
                "lot_id", lot, "item_id", 20, "site_id", 1, "warehouse_id", warehouse, "unit", "EA",
                "quantity", qty, "unit_cost", cost, "unit_cost_at_time", cost, "ref_type", side, "ref_code", pair));
    }

    static void history(RevalueRows rows, long id, long header, long tx, long lot,
                                int q, int lotAvailable, int siteAvailable, int avg, String command) {
        int layerCost = lot == 503 ? 200 : 100;
        add(rows, "lot_history", row("id", id, "inv_header_id", header, "inv_transaction_id", tx, "lot_id", lot,
                "item_id", 20, "quantity", q, "available", lotAvailable, "command", command,
                "unit_cost", layerCost, "total_amount", layerCost * q, "old_data", "{\"allocated\":9,\"audit\":\"keep\"}"));
        add(rows, "item_site_history", row("id", id + 1000, "inv_header_id", header, "item_site_id", 200,
                "item_id", 20, "site_id", 0, "quantity", q, "available", siteAvailable, "command", command,
                "transaction_ids", "[" + tx + "]", "average_cost", avg, "last_cost", header >= 5 ? 200 : 100,
                "standard_cost", 19));
        ObjectNode master = rows.get("lot_master", lot);
        long warehouse = RevalueRows.number(master, "warehouse_id");
        long site = RevalueRows.number(master, "site_id");
        BigDecimal onHand = rows.all("item_warehouse_history").stream()
                .filter(h -> RevalueRows.number(h, "warehouse_id") == warehouse && RevalueRows.number(h, "site_id") == site)
                .map(h -> "INCREASE".equals(RevalueRows.text(h, "command")) ? RevalueRows.value(h, "quantity")
                        : RevalueRows.value(h, "quantity").negate()).reduce(BigDecimal.ZERO, BigDecimal::add);
        onHand = "INCREASE".equals(command) ? onHand.add(BigDecimal.valueOf(q)) : onHand.subtract(BigDecimal.valueOf(q));
        add(rows, "item_warehouse_history", row("id", id + 2000, "inv_header_id", header,
                "inv_transaction_id", tx, "item_id", 20, "site_id", site, "warehouse_id", warehouse,
                "quantity", q, "command", command, "on_hand", onHand, "available", onHand, "allocated", 0));
    }
}
