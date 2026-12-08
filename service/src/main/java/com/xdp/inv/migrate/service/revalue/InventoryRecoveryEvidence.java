package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.xdp.inv.migrate.service.revalue.RevalueRows.decimal;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.error;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.id;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.number;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.object;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.text;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.warehouseKey;

/** Adapter chỉ cho bằng chứng do rebuild sinh: nối ID và dựng movement ảo, không tạo/sửa phân bổ nguồn. */
final class InventoryRecoveryEvidence {

    private InventoryRecoveryEvidence() {
    }

    /** Sửa đúng lỗi overload cũ: history lưu ID allocation thay vì ID dòng phiếu hủy.
     * Chỉ sửa khi chính ID lỗi resolve duy nhất về allocation khớp mọi dimension/lượng;
     * không tìm gần đúng bằng hàng hóa, không đổi lượng hoặc định danh history.
     */
    static void repairCancellationHistoryReferences(RevalueRows rows) {
        for (ObjectNode history : rows.all("lot_history")) {
            long wrongReference = number(history, "inv_transaction_id");
            if (number(history, "status") == 0 || rows.find("inv_transaction", wrongReference) != null) {
                continue;
            }
            ObjectNode allocation = rows.find("lot_transaction", wrongReference);
            ObjectNode header = rows.find("inv_header", number(history, "inv_header_id"));
            ObjectNode line = allocation == null ? null
                    : rows.find("inv_transaction", number(allocation, "inv_transaction_id"));
            if (line == null || number(allocation, "status") == 0 || number(line, "status") == 0
                    || number(header, "status") != 1 || !RevalueMovementPolicy.cancel(header)
                    || !RevalueMovementPolicy.increase(header)
                    || !"INCREASE".equals(text(history, "command"))
                    || !warehouseKey(history).equals(warehouseKey(allocation))
                    || number(history, "company_id") != number(allocation, "company_id")
                    || number(history, "lot_id") != number(allocation, "lot_id")
                    || number(history, "inv_header_id") != number(allocation, "inv_header_id")
                    || number(line, "inv_header_id") != number(header, "id")
                    || number(line, "ref_id") <= 0
                    || !text(history, "unit").equals(text(allocation, "unit"))
                    || decimal(history, "quantity") == null || decimal(allocation, "quantity") == null
                    || decimal(history, "quantity").compareTo(decimal(allocation, "quantity")) != 0) {
                continue;
            }
            ObjectNode old = object(history.get("old_data"));
            old.put("legacyCancellationAllocationId", wrongReference);
            rows.json("lot_history", history, "old_data", old);
            rows.patch("lot_history", history, "inv_transaction_id", RevalueRows.JSON.valueToTree(id(line)));
        }
    }

    /** GR duyệt tay có thể chỉ lưu lot_id và lịch sử nhập. Dựng movement trong RAM khi hai nguồn khớp duy nhất. */
    static ObjectNode postedReceiptAllocation(ObjectNode line, ObjectNode lot, List<ObjectNode> histories,
                                              BigDecimal baseQuantity) {
        return postedAllocation(line, lot, histories, baseQuantity, "INCREASE");
    }

    /** Hủy GR không sinh lot_transaction; chỉ dùng lịch sử đảo khớp duy nhất và có ref_id nguồn. */
    static ObjectNode postedCancellationAllocation(ObjectNode line, ObjectNode lot, List<ObjectNode> histories,
                                                   BigDecimal baseQuantity, boolean increase) {
        if (number(line, "ref_id") <= 0) {
            return null;
        }
        return postedAllocation(line, lot, histories, baseQuantity, increase ? "INCREASE" : "DECREASE");
    }

    private static ObjectNode postedAllocation(ObjectNode line, ObjectNode lot, List<ObjectNode> histories,
                                               BigDecimal baseQuantity, String command) {
        if (lot == null || histories.size() != 1) {
            return null;
        }
        ObjectNode history = histories.getFirst();
        BigDecimal historyQuantity = decimal(history, "quantity");
        if (number(history, "inv_header_id") != number(line, "inv_header_id")
                || number(history, "lot_id") != id(lot)
                || !command.equalsIgnoreCase(text(history, "command"))
                || !warehouseKey(line).equals(warehouseKey(history))
                || !warehouseKey(line).equals(warehouseKey(lot))
                || historyQuantity == null || historyQuantity.compareTo(baseQuantity) != 0) {
            return null;
        }
        return line.deepCopy().put("id", -id(line)).put("inv_transaction_id", id(line))
                .put("ref_type", "").put("ref_code", "");
    }

    static void prepare(RevalueRows rows, boolean rebuilding) {
        Map<Long, Set<Long>> receiptLots = new HashMap<>();
        for (ObjectNode history : rows.all("lot_history")) {
            ObjectNode old = object(history.get("old_data"));
            JsonNode proof = old.path("inventoryRebuild");
            if (!rebuilding && !InventoryRevalueCalculator.ENGINE.equals(proof.path("valuationEngine").asText())) {
                continue;
            }
            for (JsonNode link : proof.path("links")) {
                String table = "INV_TRANSACTION".equals(link.path("sourceTable").asText())
                        ? "inv_transaction" : "lot_transaction";
                ObjectNode source = rows.find(table, link.path("sourceId").asLong());
                long lot = link.path("resolvedLotId").asLong();
                if (source == null || lot <= 0) {
                    continue;
                }
                if (rebuilding) {
                    rows.sourceView(table, source, "lot_id", RevalueRows.JSON.valueToTree(lot));
                }
                if ("inv_transaction".equals(table)) {
                    receiptLots.computeIfAbsent(id(source), ignored -> new HashSet<>()).add(lot);
                }
            }
        }
        Set<Long> allocated = new HashSet<>();
        for (ObjectNode allocation : rows.all("lot_transaction")) {
            if (number(allocation, "status") != 0) {
                allocated.add(number(allocation, "inv_transaction_id"));
            }
        }
        for (ObjectNode line : rows.all("inv_transaction")) {
            ObjectNode data = object(line.get("data"));
            if (text(line, "pricing_method").isBlank()) {
                String method = text(data, "inventoryRevaluationPricingMethod");
                if (method.isBlank() && rebuilding) {
                    method = text(rows.find("item", number(line, "item_id")), "pricing_method");
                }
                if (!method.isBlank()) {
                    // Chỉ RAM; markValued giữ phương pháp đã dùng trong data khi merge thành công.
                    rows.sourceView("inv_transaction", line, "pricing_method", RevalueRows.JSON.valueToTree(method));
                }
            }
            BigDecimal quantity = decimal(line, "quantity");
            if (rebuilding && decimal(line, "total_amount") == null && quantity != null
                    && decimal(line, "unit_cost") != null) {
                rows.money("inv_transaction", line, "total_amount", quantity.multiply(decimal(line, "unit_cost")));
            }
            Set<Long> lots = receiptLots.getOrDefault(id(line), Set.of());
            if (allocated.contains(id(line)) || lots.isEmpty()) {
                continue;
            }
            if (lots.size() != 1) {
                throw error("RECOVERY_ALLOCATION_AMBIGUOUS", "inv_transaction", line,
                        "Dòng không có lot_transaction nhưng bằng chứng trỏ nhiều lô. Cần phục hồi phân bổ rõ trước khi tính tiền.");
            }
            ObjectNode header = rows.find("inv_header", number(line, "inv_header_id"));
            if (RevalueMovementPolicy.transfer(header)) {
                throw error("RECOVERY_TRANSFER_ALLOCATION", "inv_transaction", line,
                        "Điều chuyển cần đủ phân bổ SOURCE/TARGET, không sinh movement ảo cho một vế.");
            }
            ObjectNode movement = line.deepCopy();
            movement.put("id", -id(line)).put("inv_transaction_id", id(line)).put("lot_id", lots.iterator().next());
            movement.put("quantity", quantity).put("ref_type", "").put("ref_code", "");
            // ID âm chỉ là movement RAM có provenance duy nhất; repository tuyệt đối không INSERT hoặc UPDATE ID này.
            rows.add("lot_transaction", movement);
        }
    }
}
