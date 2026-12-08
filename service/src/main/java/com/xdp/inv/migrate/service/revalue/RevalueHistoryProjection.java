package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.service.revalue.InventoryRevalueCalculator.Event;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.warehouseKey;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.JSON;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.ZERO;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.error;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.id;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.money;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.number;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.object;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.text;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.value;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.requireEqual;

/** Ghép và đối soát ba history bằng chỉ mục RAM; giữ ID, lượng và snapshot phi tiền. */
@RequiredArgsConstructor
final class RevalueHistoryProjection {

    private static final MathContext MC = MathContext.DECIMAL128;
    private final RevalueRows rows;
    private final Map<Long, ObjectNode> headers;
    private final List<Event> events;
    private final Predicate<ObjectNode> posted;
    private final boolean recoveryTimeline;
    private final boolean recoveryReferences;

    private boolean active(ObjectNode row) {
        return number(row, "status") != 0;
    }

    void refresh() {
        Map<String, List<Event>> byLot = events.stream().collect(Collectors.groupingBy(e ->
                e.header() + ":" + e.transaction() + ":" + e.lot() + ":" + e.command()));
        Map<String, List<Event>> bySite = events.stream().collect(Collectors.groupingBy(e ->
                e.header() + ":" + e.site() + ":" + e.command()));
        Map<String, List<Event>> bySiteTransaction = events.stream().collect(Collectors.groupingBy(e ->
                e.header() + ":" + e.site() + ":" + e.command() + ":" + e.transaction()));
        Map<Event, Integer> order = new HashMap<>();
        for (int i = 0; i < events.size(); i++) {
            order.put(events.get(i), i);
        }
        Set<String> foundLots = new HashSet<>();
        Set<Event> foundSites = new HashSet<>();
        for (ObjectNode history : rows.all("lot_history")) {
            if (!active(history) || !headers.containsKey(number(history, "inv_header_id"))
                    || !posted.test(headers.get(number(history, "inv_header_id")))) {
                continue;
            }
            String key = number(history, "inv_header_id") + ":" + number(history, "inv_transaction_id") + ":"
                    + number(history, "lot_id") + ":" + text(history, "command").toUpperCase(Locale.ROOT);
            List<Event> matched = byLot.getOrDefault(key, List.of());
            if (matched.isEmpty() || !foundLots.add(key)) {
                throw error("LOT_HISTORY_MAPPING", "lot_history", history,
                        "History không ánh xạ duy nhất về movement; cần phục hồi/đối soát trước, không ghi đè ID lịch sử.");
            }
            BigDecimal q = matched.stream().map(Event::quantity).reduce(ZERO, BigDecimal::add);
            requireEqual(history, "quantity", q, "lot_history");
            if (recoveryTimeline) {
                rows.patch("lot_history", history, "available", JSON.valueToTree(matched.getLast().lotAfterQty()));
            } else {
                requireEqual(history, "available", matched.getLast().lotAfterQty(), "lot_history");
            }
            BigDecimal amount = matched.stream().map(Event::layerAmount).reduce(ZERO, BigDecimal::add);
            rows.money("lot_history", history, "unit_cost", q.signum() == 0
                    ? matched.getLast().layerCost() : amount.divide(q, MC));
            rows.money("lot_history", history, "total_amount", amount);
            ObjectNode old = object(history.get("old_data"));
            old.put("unitCost", money(matched.getFirst().lotBeforeCost()));
            old.put("totalAmount", money(matched.getFirst().lotBeforeAmount()));
            if (recoveryTimeline) {
                old.put("available", matched.getFirst().lotBeforeQty()).put("inventoryRebuildOrder", order.get(matched.getFirst()));
            }
            rows.json("lot_history", history, "old_data", old);
        }
        if (foundLots.size() != byLot.size()) {
            throw error("LOT_HISTORY_MISSING", "lot_history", null,
                    "Thiếu history cho " + (byLot.size() - foundLots.size()) + " movement lô. Phục hồi history rồi check lại.");
        }
        for (ObjectNode history : rows.all("item_site_history")) {
            ObjectNode header = headers.get(number(history, "inv_header_id"));
            if (!active(history) || header == null || !posted.test(header)) {
                continue;
            }
            String key = id(header) + ":" + number(history, "item_site_id") + ":" + text(history, "command").toUpperCase(Locale.ROOT);
            List<Event> candidates = bySite.getOrDefault(key, List.of());
            Set<Long> ids = transactionIds(history);
            if (recoveryReferences && ids.stream().anyMatch(transaction -> !bySiteTransaction.containsKey(key + ":" + transaction))) {
                throw error("SITE_HISTORY_MAPPING", "item_site_history", history,
                        "transaction_ids chứa dòng không thuộc phiếu, bucket hoặc chiều movement của history.");
            }
            List<Event> matched = ids.isEmpty() ? candidates : ids.stream()
                    .flatMap(transaction -> bySiteTransaction.getOrDefault(key + ":" + transaction, List.of()).stream())
                    .sorted(Comparator.comparingInt(order::get)).toList();
            if (matched.isEmpty()) {
                throw error("SITE_HISTORY_MAPPING", "item_site_history", history, "History WAC không khớp movement của phiếu.");
            }
            for (Event event : matched) {
                if (!foundSites.add(event)) {
                    throw error("SITE_HISTORY_DUPLICATE", "item_site_history", history, "Movement bị tính vào nhiều history WAC.");
                }
            }
            requireEqual(history, "quantity", matched.stream().map(Event::quantity).reduce(ZERO, BigDecimal::add), "item_site_history");
            Event first = matched.getFirst();
            Event last = matched.getLast();
            if (recoveryTimeline) {
                // Đây là workspace dựng sạch: phục hồi số dư history theo thứ tự SOURCE/TARGET của ledger.
                // Endpoint sửa giá trên bảng chuẩn luôn đi nhánh strict phía dưới, không được sửa lượng.
                rows.patch("item_site_history", history, "available", JSON.valueToTree(last.siteAfter().quantity()));
            } else {
                requireEqual(history, "available", last.siteAfter().quantity(), "item_site_history");
            }
            rows.money("item_site_history", history, "average_cost", last.siteAfter().averageCost());
            rows.money("item_site_history", history, "last_cost", last.lastAfter());
            ObjectNode old = object(history.get("old_data"));
            old.put("averageCost", money(first.siteBefore().averageCost()));
            old.put("lastCost", money(first.lastBefore()));
            if (recoveryTimeline) {
                old.put("available", first.siteBefore().quantity()).put("onHand", first.siteBefore().quantity());
                old.put("inventoryRebuildOrder", order.get(first));
            }
            rows.json("item_site_history", history, "old_data", old);
        }
        long expected = events.size();
        if (foundSites.size() != expected) {
            throw error("SITE_HISTORY_MISSING", "item_site_history", null, "Thiếu history WAC cho movement đã posted; cần phục hồi trước.");
        }
        warehouseHistories(order);
    }

    private void warehouseHistories(Map<Event, Integer> order) {
        Map<String, List<Event>> byBucket = events.stream().collect(Collectors.groupingBy(event -> event.header() + ":"
                + warehouseKey(rows.get("lot_master", event.lot())) + ":" + event.command()));
        Map<String, List<Event>> byTransaction = events.stream().collect(Collectors.groupingBy(event -> event.header() + ":"
                + warehouseKey(rows.get("lot_master", event.lot())) + ":" + event.command() + ":" + event.transaction()));
        Map<String, BigDecimal> running = new HashMap<>();
        Map<Event, BigDecimal> after = new HashMap<>();
        for (Event event : events) {
            String key = warehouseKey(rows.get("lot_master", event.lot()));
            BigDecimal previous = running.getOrDefault(key, ZERO);
            BigDecimal next = "INCREASE".equals(event.command())
                    ? previous.add(event.quantity()) : previous.subtract(event.quantity());
            running.put(key, next);
            after.put(event, next);
        }
        Set<Event> covered = new HashSet<>();
        for (ObjectNode history : rows.all("item_warehouse_history")) {
            ObjectNode header = headers.get(number(history, "inv_header_id"));
            if (!active(history) || header == null || !posted.test(header)) {
                continue;
            }
            String key = id(header) + ":" + warehouseKey(history) + ":" + text(history, "command").toUpperCase(Locale.ROOT);
            long transaction = number(history, "inv_transaction_id");
            List<Event> bucket = transaction == 0 ? byBucket.getOrDefault(key, List.of())
                    : byTransaction.getOrDefault(key + ":" + transaction, List.of());
            List<Event> matched = bucket.stream().filter(event -> number(history, "lot_transaction_id") == 0
                    || number(history, "lot_transaction_id") == event.allocation()).toList();
            if (matched.isEmpty()) {
                throw error("WAREHOUSE_HISTORY_MAPPING", "item_warehouse_history", history, "History kho không khớp movement/transaction/phân bổ của phiếu.");
            }
            for (Event event : matched) {
                if (!covered.add(event)) {
                    throw error("WAREHOUSE_HISTORY_DUPLICATE", "item_warehouse_history", history, "Movement bị tính nhiều lần ở history kho.");
                }
            }
            requireEqual(history, "quantity", matched.stream().map(Event::quantity).reduce(ZERO, BigDecimal::add),
                    "item_warehouse_history");
            if (recoveryTimeline) {
                // Replay SQL legacy xếp GI theo header ID có thể trước TRANSFER cùng ngày.
                // Workspace dựng sạch phải dùng cùng ordinal của calculator ở cả ba history; không sửa lượng nguồn.
                BigDecimal onHand = after.get(matched.getLast());
                rows.patch("item_warehouse_history", history, "on_hand", JSON.valueToTree(onHand));
                rows.patch("item_warehouse_history", history, "available",
                        JSON.valueToTree(onHand.subtract(value(history, "allocated"))));
                ObjectNode old = object(history.get("old_data"));
                Event first = matched.getFirst();
                BigDecimal before = after.get(first).subtract("INCREASE".equals(first.command())
                        ? first.quantity() : first.quantity().negate());
                old.put("onHand", before).put("available", before.subtract(value(history, "allocated")))
                        .put("inventoryRebuildOrder", order.get(first));
                rows.json("item_warehouse_history", history, "old_data", old);
            } else {
                requireEqual(history, "on_hand", after.get(matched.getLast()), "item_warehouse_history");
            }
            requireEqual(history, "available", value(history, "on_hand").subtract(value(history, "allocated")),
                    "item_warehouse_history");
        }
        if (covered.size() != events.size()) {
            throw error("WAREHOUSE_HISTORY_MISSING", "item_warehouse_history", null,
                    "Thiếu history kho cho movement đã posted. Phục hồi/đối soát đủ ba cặp trước khi sửa phần tiền.");
        }
    }

    private Set<Long> transactionIds(ObjectNode history) {
        JsonNode node = history.get("transaction_ids");
        if (node == null || node.isNull() || node.asText().isBlank() && !node.isArray()) {
            return Set.of();
        }
        try {
            JsonNode list = node.isArray() ? node : JSON.readTree(node.asText());
            if (list == null || !list.isArray()) {
                throw error("TRANSACTION_IDS_INVALID", "item_site_history", history,
                        "transaction_ids phải là mảng ID khi đã khai báo; cần đối soát history.");
            }
            Set<Long> ids = new HashSet<>();
            for (JsonNode entry : list) {
                if (!entry.isIntegralNumber() || !entry.canConvertToLong() || entry.asLong() <= 0) {
                    throw error("TRANSACTION_IDS_INVALID", "item_site_history", history,
                            "transaction_ids chứa ID không hợp lệ; cần đối soát history trước khi sửa giá.");
                }
                // Runtime ghi cùng ID cho mỗi lô đã xuất. Recovery và job tháng
                // gom ID trước, vẫn đối soát đúng bucket/chiều, tổng lượng và coverage từng movement.
                if (!ids.add(entry.asLong()) && !recoveryReferences) {
                    throw error("TRANSACTION_IDS_INVALID", "item_site_history", history,
                            "transaction_ids chứa ID trùng; cần đối soát history trước khi sửa giá.");
                }
            }
            return ids;
        } catch (JsonProcessingException failure) {
            throw error("TRANSACTION_IDS_INVALID", "item_site_history", history,
                    "transaction_ids không đọc được; cần đối soát history.", failure);
        }
    }

}
