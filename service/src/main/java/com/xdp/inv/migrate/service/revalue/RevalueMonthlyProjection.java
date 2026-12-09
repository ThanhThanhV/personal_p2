package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.service.revalue.InventoryRevalueCalculator.Event;
import com.xdp.inv.migrate.service.revalue.InventoryRevalueCalculator.Valuation;
import com.xdp.inv.service.summary.MonthlyWarehouseValuation;
import com.xdp.lib.utils.SnowflakeId;
import lombok.RequiredArgsConstructor;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.xdp.inv.migrate.service.revalue.InventoryRevalueCalculator.ZONE;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.JSON;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.ZERO;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.error;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.money;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.number;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.object;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.text;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.requireEqual;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.time;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.adjust;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.cancel;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.date;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.increase;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.isReturn;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.transfer;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.warehouseKey;

/** Checkpoint tiền theo ledger movement đã chốt; không có JDBC hoặc reprice GI bằng bình quân tháng. */
@RequiredArgsConstructor
final class RevalueMonthlyProjection {

    private static final MathContext MC = MathContext.DECIMAL128;
    private final RevalueRows rows;
    private final Map<Long, ObjectNode> headers;
    private final List<Event> events;
    private final Map<Long, Valuation> valuations;
    private final Set<Long> neutralIssueTransactions;

    RevalueMonthlyProjection(RevalueRows rows, Map<Long, ObjectNode> headers, List<Event> events,
                             Map<Long, Valuation> valuations) {
        this(rows, headers, events, valuations, Set.of());
    }

    private record Month(BigDecimal incomingQty, BigDecimal outgoingQty, BigDecimal incoming,
                         BigDecimal fixedOutgoing, BigDecimal averageOutgoingQty,
                         BigDecimal neutralQty, BigDecimal neutralAmount) {
        static Month empty() {
            return new Month(ZERO, ZERO, ZERO, ZERO, ZERO, ZERO, ZERO);
        }

        Month add(BigDecimal quantity, BigDecimal amount, boolean increase, boolean monthlyAverage,
                  boolean neutralDecrease) {
            if (increase) {
                return new Month(incomingQty.add(quantity), outgoingQty, incoming.add(amount), fixedOutgoing,
                        averageOutgoingQty, neutralQty, neutralAmount);
            }
            return new Month(incomingQty, outgoingQty.add(quantity), incoming,
                    monthlyAverage ? fixedOutgoing : fixedOutgoing.add(amount),
                    monthlyAverage ? averageOutgoingQty.add(quantity) : averageOutgoingQty,
                    neutralDecrease ? neutralQty.add(quantity) : neutralQty,
                    neutralDecrease ? neutralAmount.add(amount) : neutralAmount);
        }
    }

    void refresh() {
        refresh(false);
    }

    void refresh(boolean rebuildQuantities) {
        refresh(rebuildQuantities, rebuildQuantities);
    }

    void refresh(boolean rebuildQuantities, boolean monthlyAverageAtWarehouse) {
        // Gom movement một lượt rồi prefix theo tháng: O(movement + bucket*month), không quét toàn chuỗi mỗi tháng.
        Map<String, Map<LocalDate, Month>> monthly = new HashMap<>();
        Map<String, ObjectNode> dimensions = new HashMap<>();
        for (Event event : events) {
            ObjectNode lot = rows.get("lot_master", event.lot());
            String key = warehouseKey(lot);
            dimensions.putIfAbsent(key, lot);
            LocalDate month = date(headers.get(event.header())).withDayOfMonth(1);
            BigDecimal amount = event.layerAmount();
            ObjectNode header = headers.get(event.header());
            if (adjust(header) && event.quantity().signum() == 0) {
                // DIRECT/INVOICE có movement chỉ điều chỉnh tiền. Giữ quantity=0 và chuyển đúng giá trị Site,
                // không làm mất amount bằng công thức 0 * giá lô hoặc chia valuation.quantity=0.
                amount = event.siteAfter().amount().subtract(event.siteBefore().amount()).abs();
            }
            if (!transfer(header) && !adjust(header) && !isReturn(header)) {
                Valuation valuation = valuations.get(event.transaction());
                amount = valuation.inventory().multiply(event.quantity()).divide(valuation.quantity(), MC);
            }
            boolean receipt = "INCREASE".equals(event.command());
            ObjectNode line = rows.get("inv_transaction", event.transaction());
            boolean monthlyAverage = !receipt && !transfer(header) && !adjust(header) && !isReturn(header) && !cancel(header)
                    // Hai vế hủy cùng thời điểm dùng cùng tiền nguồn; định giá lại riêng
                    // vế xuất theo bình quân tháng sẽ phá hiệu lực ròng bằng không.
                    && !neutralIssueTransactions.contains(event.transaction())
                    && "MOVING_AVERAGE".equalsIgnoreCase(text(line, "pricing_method"))
                    && (monthlyAverageAtWarehouse
                        || object(line.get("data")).path("inventoryWacMonthlyWarehouseAverage").asBoolean());
            Map<LocalDate, Month> bucket = monthly.computeIfAbsent(key, ignored -> new HashMap<>());
            ObjectNode source = rows.find("inv_transaction", number(line, "ref_id"));
            ObjectNode sourceHeader = source == null ? null : headers.get(number(source, "inv_header_id"));
            boolean neutralDecrease = !receipt && (neutralIssueTransactions.contains(event.transaction())
                    || cancel(header) && sourceHeader != null
                    && time(header, "trans_date").equals(time(sourceHeader, "trans_date")));
            bucket.put(month, bucket.getOrDefault(month, Month.empty()).add(event.quantity(), amount,
                    receipt, monthlyAverage, neutralDecrease));
        }
        Map<String, ObjectNode> existing = new HashMap<>();
        for (ObjectNode row : rows.all("warehouse_monthly_summary")) {
            if (existing.put(warehouseKey(row) + ":" + text(row, "month_date"), row) != null) {
                throw error("SUMMARY_DUPLICATE", "warehouse_monthly_summary", row, "Checkpoint trùng bucket/tháng.");
            }
        }
        LocalDate horizon = LocalDate.now(ZONE).withDayOfMonth(1);
        int checkpoints = 0;
        for (Map.Entry<String, Map<LocalDate, Month>> entry : monthly.entrySet()) {
            Map<LocalDate, Month> bucket = entry.getValue();
            LocalDate first = bucket.keySet().stream().min(Comparator.naturalOrder()).orElseThrow();
            LocalDate last = bucket.keySet().stream().max(Comparator.naturalOrder()).orElseThrow();
            if (last.isBefore(horizon)) {
                last = horizon;
            }
            if (ChronoUnit.MONTHS.between(first, last) > 120) {
                throw error("SUMMARY_PERIOD_LIMIT", "warehouse_monthly_summary", null,
                        "Chuỗi dài hơn 120 tháng; cần kế hoạch checkpoint được đối soát để giới hạn phạm vi.");
            }
            BigDecimal openingQty = ZERO;
            BigDecimal opening = ZERO;
            ObjectNode dimension = dimensions.get(entry.getKey());
            for (LocalDate month = first; !month.isAfter(last); month = month.plusMonths(1)) {
                if (++checkpoints > 50_000) {
                    throw error("SUMMARY_SCOPE_LIMIT", "warehouse_monthly_summary", null,
                            "Phạm vi vượt 50000 checkpoint. Chia nhóm hàng độc lập; không commit nửa chuỗi.");
                }
                Month movement = bucket.getOrDefault(month, Month.empty());
                BigDecimal closingQty = openingQty.add(movement.incomingQty()).subtract(movement.outgoingQty());
                ObjectNode row = existing.get(entry.getKey() + ":" + month);
                BigDecimal outgoing = movement.fixedOutgoing();
                if (movement.averageOutgoingQty().signum() > 0) {
                    // Báo cáo kho dùng bình quân tháng của chính kho. Giá vốn chứng từ vẫn theo pricing scope của phiếu.
                    try {
                        // Giữ tổng nhập/xuất để truy vết, nhưng loại lượng/tiền của cặp
                        // hủy cùng thời điểm khỏi mẫu số giá tháng. Cặp ròng 0 không
                        // được làm đổi đơn giá các lần xuất còn hiệu lực trong tháng.
                        outgoing = MonthlyWarehouseValuation.calculate(openingQty, opening,
                                movement.incomingQty().subtract(movement.neutralQty()),
                                movement.incoming().subtract(movement.neutralAmount()), movement.averageOutgoingQty(),
                                movement.outgoingQty().subtract(movement.averageOutgoingQty()).subtract(movement.neutralQty()),
                                movement.fixedOutgoing().subtract(movement.neutralAmount()))
                                .decreaseAmount().add(movement.neutralAmount());
                    } catch (IllegalArgumentException failure) {
                        throw error("SUMMARY_VALUE_BASIS", "warehouse_monthly_summary", row == null ? dimension : row,
                                "Checkpoint tháng " + month + " tại kho " + number(dimension, "warehouse_id")
                                        + " không cân được theo bình quân tháng. " + failure.getMessage(), failure);
                    }
                }
                BigDecimal closing = opening.add(movement.incoming()).subtract(outgoing);
                // Cột quantity checkpoint hiện có scale=6. Không ghi số đã làm tròn làm mất lượng
                // rồi để lần refresh sau lệch với movement scale=12; cần nâng/đối soát schema riêng trước.
                if (List.of(openingQty, movement.incomingQty(), movement.outgoingQty(), closingQty).stream()
                        .anyMatch(quantity -> quantity.compareTo(money(quantity)) != 0)) {
                    throw error("SUMMARY_QUANTITY_PRECISION", "warehouse_monthly_summary", dimensions.get(entry.getKey()),
                            "Lượng checkpoint tháng " + month + " vượt 6 chữ số lẻ của schema báo cáo. "
                                    + "Cần đối soát precision trước khi revalue; không làm tròn hoặc sửa lượng movement.");
                }
                boolean created = row == null;
                if (created) {
                    row = JSON.createObjectNode().put("id", SnowflakeId.getInstance().nextId())
                            .put("company_id", number(dimension, "company_id")).put("item_id", number(dimension, "item_id"))
                            .put("site_id", number(dimension, "site_id")).put("warehouse_id", number(dimension, "warehouse_id"))
                            .put("month_date", month.toString()).put("unit", text(dimension, "unit"))
                            .put("status", 1).put("version", 0).put("closed", true);
                    if (number(dimension, "location_id") == 0) {
                        row.putNull("location_id");
                    } else {
                        row.put("location_id", number(dimension, "location_id"));
                    }
                    String locationType = text(dimension, "location_type");
                    row.put("location_type", locationType.isBlank()
                            ? number(dimension, "location_id") > 0 ? "location" : "warehouse" : locationType.toLowerCase(Locale.ROOT));
                    row.put("opening_qty", money(openingQty)).put("import_qty", money(movement.incomingQty()))
                            .put("export_qty", money(movement.outgoingQty())).put("closing_qty", money(closingQty));
                } else if (!rebuildQuantities) {
                    requireEqual(row, "opening_qty", openingQty, "warehouse_monthly_summary");
                    requireEqual(row, "import_qty", movement.incomingQty(), "warehouse_monthly_summary");
                    requireEqual(row, "export_qty", movement.outgoingQty(), "warehouse_monthly_summary");
                    requireEqual(row, "closing_qty", closingQty, "warehouse_monthly_summary");
                }
                if (closingQty.signum() < 0 || closingQty.signum() > 0 && closing.signum() < 0
                        || closingQty.signum() == 0 && money(closing).signum() != 0) {
                    throw error("SUMMARY_VALUE_BASIS", "warehouse_monthly_summary", row,
                            "Checkpoint tháng " + month + " chưa cân cho hàng " + number(dimension, "item_id")
                                    + ", kho " + number(dimension, "warehouse_id") + ". Lượng cuối=" + closingQty
                                    + ", tiền đầu=" + money(opening) + ", tiền nhập=" + money(movement.incoming())
                                    + ", tiền xuất=" + money(outgoing) + ", tiền cuối=" + money(closing)
                                    + ". Cần đối soát bridge giá WAC nhà máy/giá trị theo kho; không ép số tiền về 0.");
                }
                if (closingQty.signum() == 0) {
                    // Phép chia DECIMAL128 có thể để lại sai số nhỏ hơn độ chính xác của cột tiền.
                    closing = ZERO;
                }
                BigDecimal average = closingQty.signum() == 0 ? ZERO : closing.divide(closingQty, MC);
                if (created) {
                    row.put("opening_amount", money(opening)).put("import_amount", money(movement.incoming()))
                            .put("export_amount", money(outgoing)).put("closing_amount", money(closing))
                            .put("average_cost", money(average));
                    rows.insert("warehouse_monthly_summary", row);
                } else {
                    if (rebuildQuantities) {
                        // Phục hồi WAC lấy ledger làm nguồn; checkpoint cũ là kết quả cần sửa, không là điều kiện chặn.
                        rows.money("warehouse_monthly_summary", row, "opening_qty", openingQty);
                        rows.money("warehouse_monthly_summary", row, "import_qty", movement.incomingQty());
                        rows.money("warehouse_monthly_summary", row, "export_qty", movement.outgoingQty());
                        rows.money("warehouse_monthly_summary", row, "closing_qty", closingQty);
                    }
                    rows.money("warehouse_monthly_summary", row, "opening_amount", opening);
                    rows.money("warehouse_monthly_summary", row, "import_amount", movement.incoming());
                    rows.money("warehouse_monthly_summary", row, "export_amount", outgoing);
                    rows.money("warehouse_monthly_summary", row, "closing_amount", closing);
                    rows.money("warehouse_monthly_summary", row, "average_cost", average);
                }
                openingQty = closingQty;
                opening = closing;
            }
        }
    }

}
