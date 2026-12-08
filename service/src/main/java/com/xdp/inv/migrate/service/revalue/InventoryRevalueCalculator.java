package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.handler.sync_calculation.common.WacCalculator;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest.Document;
import com.xdp.inv.migrate.dto.inventory.InventoryRevalueRequest.Line;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.PriorityQueue;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.adjust;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.cancel;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.date;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.increase;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.isReturn;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.transfer;
import static com.xdp.inv.migrate.service.revalue.RevalueMovementPolicy.warehouseKey;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.requireEqual;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.ZERO;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.decimal;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.error;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.id;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.money;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.number;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.object;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.required;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.text;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.time;
import static com.xdp.inv.migrate.service.revalue.RevalueRows.value;

/**
 * Replay tiền một lượt theo thứ tự nghiệp vụ: nguồn giá -> lô -> bucket WAC -> movement phụ thuộc.
 * Lớp này thuần bộ nhớ: không repository, API, save hoặc lazy JPA trong bất kỳ vòng xử lý nào.
 * Hai sổ site-WAC và layer cost được giữ riêng; transfer không ép giá layer bằng WAC nguồn.
 */
final class InventoryRevalueCalculator {

    static final String ENGINE = "inventory-revalue-1";
    static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final MathContext MC = MathContext.DECIMAL128;
    private static final Set<String> METHODS = Set.of("MOVING_AVERAGE", "LOT", "FIFO", "LIFO", "FEFO",
            "MANUAL_SPECIFIC_COST", "STANDARD_COST", "NO_COST");

    record Valuation(BigDecimal quantity, BigDecimal actual, BigDecimal inventory) { }

    record Event(long header, long transaction, long allocation, long lot, long site, String command, BigDecimal quantity,
                 BigDecimal layerCost, BigDecimal layerAmount, BigDecimal lotBeforeQty, BigDecimal lotBeforeCost,
                 BigDecimal lotBeforeAmount, BigDecimal lotAfterQty, WacCalculator.State siteBefore,
                 WacCalculator.State siteAfter, BigDecimal lastBefore, BigDecimal lastAfter) { }

    private record Lot(BigDecimal quantity, BigDecimal cost, BigDecimal amount) { }

    private record TransferReceipt(ObjectNode allocation, BigDecimal quantity, BigDecimal cost, BigDecimal siteAmount) { }

    record Calculation(Instant earliest, List<Instant> dates, List<Map<String, Object>> roots,
                       int movements, String pricingScope, Map<String, BigDecimal> valuationBridge) { }

    private final RevalueRows rows;
    private final Set<Long> itemIds;
    private final Map<Long, ObjectNode> items;
    private final Map<Long, ObjectNode> headers;
    private final Set<Long> canceledSourceHeaders;
    private final Map<Long, List<ObjectNode>> transactions;
    private final Map<Long, List<ObjectNode>> lotsByTransaction;
    private final Map<String, ObjectNode> siteMasters;
    private final Map<Long, Lot> lotStates = new HashMap<>();
    private final Map<Long, WacCalculator.State> siteStates = new HashMap<>();
    private final Map<Long, BigDecimal> siteLastCosts = new HashMap<>();
    private final Map<Long, Valuation> valuations = new HashMap<>();
    private final Map<String, Valuation> layerSources = new HashMap<>();
    private final Map<String, Valuation> moneySources = new HashMap<>();
    private final Map<String, BigDecimal> reversedQuantities = new HashMap<>();
    private final Map<Long, BigDecimal> lotActualAmounts = new HashMap<>();
    private final Map<Long, BigDecimal> correctedManualPrices = new HashMap<>();
    private final List<Event> events = new ArrayList<>();
    private final Set<Long> neutralIssueTransactions = new HashSet<>();
    private final boolean companyPricing;
    private boolean preservePeriodSnapshots;
    private boolean buildWacPublication;
    private boolean repairBackdatedTimeline;
    private boolean refreshBackdatedSummaries = true;
    private Map<Long, List<ObjectNode>> receiptHistoryEvidence = Map.of();

    InventoryRevalueCalculator(RevalueRows rows, Set<Long> itemIds) {
        this.rows = rows;
        this.itemIds = Set.copyOf(itemIds);
        InventoryRecoveryEvidence.prepare(rows, false);
        items = index(rows.all("item"));
        headers = index(rows.all("inv_header"));
        transactions = rows.all("inv_transaction").stream().filter(this::active)
                .collect(Collectors.groupingBy(row -> number(row, "inv_header_id")));
        lotsByTransaction = rows.all("lot_transaction").stream().filter(this::active)
                .collect(Collectors.groupingBy(row -> number(row, "inv_transaction_id")));
        canceledSourceHeaders = canceledSourceHeaders();
        List<ObjectNode> configs = rows.all("config").stream().sorted(
                Comparator.comparing((ObjectNode row) -> text(row, "create_date")).thenComparingLong(RevalueRows::id)
                        .reversed()).toList();
        companyPricing = configs.isEmpty() || !"SITE".equalsIgnoreCase(text(object(configs.getFirst().get("config")), "type"));
        siteMasters = new HashMap<>();
        for (ObjectNode site : rows.all("item_site")) {
            String key = siteKey(number(site, "item_id"), number(site, "site_id"));
            if (siteMasters.put(key, site) != null) {
                throw error("BUCKET_DUPLICATE", "item_site", site, "Có nhiều master cho cùng bucket giá.");
            }
        }
    }

    Calculation calculate(InventoryRevalueRequest request) {
        return calculate(request, true, false, false);
    }

    /** Cùng thuật toán tiền cho workspace phục hồi; checkpoint tháng chỉ publish qua use case chính thức. */
    Calculation calculateRecovery(InventoryRevalueRequest request) {
        return calculate(request, false, true, true);
    }

    /** Job trên bảng chuẩn giữ snapshot PERIOD và đối soát history strict; không phục hồi lượng. */
    Calculation calculateRecoveredDocuments(InventoryRevalueRequest request) {
        prepareReceiptHistoryEvidence();
        return calculate(request, true, true, false);
    }

    Calculation calculateBackdated(boolean refreshSummaries) {
        repairBackdatedTimeline = true;
        refreshBackdatedSummaries = refreshSummaries;
        InventoryRecoveryEvidence.repairCancellationHistoryReferences(rows);
        prepareReceiptHistoryEvidence();
        InventoryRevalueRequest request = new InventoryRevalueRequest();
        request.setDocuments(List.of());
        return calculate(request, true, true, false);
    }

    private void prepareReceiptHistoryEvidence() {
        // Dùng chung bằng chứng lô đã posted cho backdate và job tháng. Chỉ dựng
        // movement trong RAM khi khớp duy nhất; job tháng vẫn kiểm strict mọi số dư.
        receiptHistoryEvidence = rows.all("lot_history").stream().filter(this::active)
                .collect(Collectors.groupingBy(history -> number(history, "inv_transaction_id")));
    }

    /** Chỉ WAC được phục hồi lượng/history/checkpoint và chốt toàn bộ kế hoạch trước merge. */
    Calculation calculateWacPlan(InventoryRevalueRequest request) {
        return calculate(request, true, true, true);
    }

    private Calculation calculate(InventoryRevalueRequest request, boolean publishProjection, boolean recovery,
                                  boolean rebuildWorkspaceTimeline) {
        preservePeriodSnapshots = recovery;
        buildWacPublication = publishProjection && rebuildWorkspaceTimeline;
        List<Map<String, Object>> roots = roots(request);
        List<ObjectNode> ordered = orderedHeaders();
        Map<Long, ObjectNode> neutralReversals = recovery ? sameInstantIssueReversals(ordered) : Map.of();
        Set<Long> completedPairs = new HashSet<>();
        Set<String> currencies = ordered.stream().map(h -> text(h, "currency")).filter(c -> !c.isBlank())
                .collect(Collectors.toSet());
        if (currencies.size() > 1) {
            throw error("CURRENCY_BASIS", "inv_header", null,
                    "Chuỗi có nhiều tiền tệ " + currencies + ". Cần đối soát mặt bằng tiền quy đổi trước khi tính WAC.");
        }
        // Chỉ đọc các chỉ mục đã dựng trong constructor; không tải thêm hoặc ghi DB theo phiếu/dòng.
        for (ObjectNode header : ordered) {
            if (completedPairs.contains(id(header))) {
                continue;
            }
            ObjectNode reversal = neutralReversals.get(id(header));
            if (reversal != null) {
                replayNeutralIssue(header, reversal);
                completedPairs.add(id(reversal));
                continue;
            }
            List<ObjectNode> lines = transactions.getOrDefault(id(header), List.of()).stream()
                    .filter(line -> itemIds.contains(number(line, "item_id")))
                    .sorted(Comparator.comparingLong(RevalueRows::id)).toList();
            for (ObjectNode line : lines) {
                replayLine(header, line);
            }
        }
        if (events.isEmpty()) {
            throw error("NO_POSTED_MOVEMENTS", "inv_header", null, "Không có movement đã ghi sổ trong phạm vi.");
        }
        // Dựng patch lịch sử/master trước; chỉ merge/revalue chính thức mới lập thêm patch kế toán và checkpoint.
        new RevalueHistoryProjection(rows, headers, events, this::posted,
                rebuildWorkspaceTimeline || repairBackdatedTimeline, recovery).refresh();
        masters();
        if (publishProjection) {
            accountingAndHeaders();
            if (refreshBackdatedSummaries) {
                new RevalueMonthlyProjection(rows, headers, events, valuations, neutralIssueTransactions)
                        .refresh(rebuildWorkspaceTimeline || repairBackdatedTimeline,
                                rebuildWorkspaceTimeline || repairBackdatedTimeline);
            }
        }
        Set<Instant> affectedDates = ordered.stream().map(h -> time(h, "trans_date")).collect(Collectors.toSet());
        // Checkpoint tháng trống cũng là dữ liệu bị ghi, phải kiểm kỳ chứ không chỉ ngày có movement.
        for (RevalueRows.Change change : rows.changes()) {
            if ("warehouse_monthly_summary".equals(change.table())) {
                ObjectNode checkpoint = rows.get(change.table(), change.id());
                affectedDates.add(LocalDate.parse(text(checkpoint, "month_date")).atStartOfDay(ZONE).toInstant());
            }
        }
        List<Instant> dates = affectedDates.stream().sorted().toList();
        Instant earliest = dates.getFirst();
        BigDecimal siteValue = siteStates.values().stream().map(WacCalculator.State::amount).reduce(ZERO, BigDecimal::add);
        BigDecimal layerValue = lotStates.values().stream().map(Lot::amount).reduce(ZERO, BigDecimal::add);
        Map<String, BigDecimal> bridge = Map.of("closingSiteValue", money(siteValue), "closingLayerValue", money(layerValue),
                "siteMinusLayerValue", money(siteValue.subtract(layerValue)));
        return new Calculation(earliest, dates, roots, events.size(), companyPricing ? "COMPANY" : "SITE", bridge);
    }

    private List<Map<String, Object>> roots(InventoryRevalueRequest request) {
        Map<String, ObjectNode> byCode = headers.values().stream()
                .collect(Collectors.toMap(h -> text(h, "code"), Function.identity()));
        List<Map<String, Object>> result = new ArrayList<>();
        boolean apply = Boolean.FALSE.equals(request.getCheck());
        for (Document document : request.getDocuments()) {
            ObjectNode header = byCode.get(document.getCode());
            if (header == null || !posted(header) || number(header, "status") != 1 || header.path("canceled").asBoolean(false)) {
                throw error("ROOT_NOT_POSTED", "inv_header", header,
                        "Phiếu " + document.getCode() + " không tồn tại, đã hủy hoặc chưa ghi sổ. Kiểm lại trạng thái WMS.");
            }
            version(header, document.getExpectedVersion(), apply, "inv_header");
            for (Line selected : document.getItems()) {
                ObjectNode line = rows.get("inv_transaction", selected.getTransactionId());
                if (number(line, "inv_header_id") != id(header) || !active(line)) {
                    throw fail(header, line, "ROOT_LINE_MISMATCH", "Dòng không thuộc phiếu hoặc đã vô hiệu hóa.");
                }
                version(line, selected.getExpectedVersion(), apply, "inv_transaction");
                if (selected.getExpectedUnitCost() != null && (decimal(line, "unit_cost") == null
                        || selected.getExpectedUnitCost().compareTo(value(line, "unit_cost")) != 0)) {
                    throw fail(header, line, "PRICE_CONFLICT", "Giá cũ khác expectedUnitCost; chạy check lại.");
                }
                String action = document.getAction();
                if ("CORRECT_SOURCE_COST".equals(action)) {
                    boolean independent = increase(header) && !transfer(header) && !cancel(header);
                    boolean manualIssue = !increase(header) && !transfer(header) && !cancel(header)
                            && "MANUAL_SPECIFIC_COST".equals(method(line));
                    if (!independent && !manualIssue) {
                        throw fail(header, line, "DERIVED_PRICE_INPUT", "Giá phiếu là giá dẫn xuất. "
                                + "Dùng REPLAY_DERIVED_COST; không nhập giá tay thay WAC hoặc sửa một vế điều chuyển.");
                    }
                    BigDecimal cost = selected.getNewUnitCost();
                    boolean noCost = "NO_COST".equals(method(line));
                    if (cost == null || cost.signum() < 0 || noCost && cost.signum() != 0
                            || !independent && !noCost && cost.signum() == 0
                            || cost.stripTrailingZeros().scale() > 6) {
                        throw fail(header, line, "NEW_PRICE_INVALID", "newUnitCost tối đa 6 chữ số lẻ; giá nhập độc lập >=0, "
                                + "giá xuất tay phải dương; NO_COST chỉ nhận 0.");
                    }
                    rows.money("inv_transaction", line, "unit_cost", cost);
                    rows.money("inv_transaction", line, "total_amount", required(line, "quantity", "inv_transaction").multiply(cost));
                    if (manualIssue && !independent) {
                        correctedManualPrices.put(id(line), cost.multiply(required(line, "quantity", "inv_transaction"))
                                .divide(baseQuantity(line), MC));
                    }
                } else if (!"REPLAY_DERIVED_COST".equals(action) || selected.getNewUnitCost() != null) {
                    throw fail(header, line, "ACTION_INVALID", "Chọn CORRECT_SOURCE_COST hoặc REPLAY_DERIVED_COST; "
                            + "nhánh tính giá dẫn xuất không nhận newUnitCost.");
                }
                result.add(Map.of("code", text(header, "code"), "headerId", id(header),
                        "expectedVersion", number(header, "version"), "transactionId", id(line),
                        "transactionVersion", number(line, "version"), "itemCode", text(items.get(number(line, "item_id")), "code")));
            }
        }
        return result;
    }

    private void replayLine(ObjectNode header, ObjectNode line) {
        String method = method(line);
        boolean periodic = preservedPeriod(line);
        if (!METHODS.contains(method) && !periodic) {
            throw fail(header, line, "PRICING_UNSUPPORTED", "Phương pháp " + method
                    + " cần pipeline kỳ/policy riêng; không thay bằng MOVING_AVERAGE.");
        }
        if ("STANDARD_COST".equals(method) && required(line, "standard_cost", "inv_transaction").signum() <= 0) {
            throw fail(header, line, "STANDARD_SNAPSHOT", "Thiếu snapshot giá chuẩn dương của giao dịch.");
        }
        if ("NO_COST".equals(method) && increase(header) && required(line, "total_amount", "inv_transaction").signum() != 0) {
            throw fail(header, line, "NO_COST_VALUE", "Nguồn NO_COST đang có tiền. Đối soát/sửa đúng nguồn trước; không biến thành hàng có giá.");
        }
        if (preservePeriodSnapshots && adjust(header) && !cancel(header)
                && Set.of("DIRECT", "INVOICE").contains(text(header, "type").toUpperCase(Locale.ROOT))
                && required(line, "quantity", "inv_transaction").signum() == 0) {
            replayValueOnlyAdjustment(header, line);
            return;
        }
        BigDecimal quantity = baseQuantity(line);
        List<ObjectNode> allocations = allocations(header, line);
        if (transfer(header)) {
            replayTransfer(header, line, allocations, quantity);
            return;
        }
        BigDecimal sum = allocations.stream().map(a -> lotQuantity(a, line)).reduce(ZERO, BigDecimal::add);
        equal(header, line, sum, quantity, "Tổng lượng lô khác base_quantity; cần đối soát phân bổ trước.");
        boolean increase = increase(header);
        BigDecimal actual = ZERO;
        BigDecimal inventory = ZERO;
        BigDecimal receiptAmount = increase && !cancel(header) ? required(line, "total_amount", "inv_transaction") : ZERO;
        if (increase && !cancel(header) && decimal(line, "unit_cost") != null
                && required(line, "quantity", "inv_transaction").multiply(value(line, "unit_cost")).subtract(receiptAmount)
                .abs().compareTo(required(line, "quantity", "inv_transaction").abs().add(BigDecimal.ONE)
                        .multiply(new BigDecimal("0.0000005"))) > 0) {
            // Giá và tiền lưu scale=6 độc lập; chỉ chấp nhận sai số tối đa nửa ulp giá × lượng + nửa ulp tiền.
            throw fail(header, line, "SOURCE_AMOUNT_MISMATCH", "Đơn giá × số lượng khác thành tiền dòng nhập. "
                    + "Cập nhật đồng thời unitCost và totalAmount đúng cùng đơn vị trước khi chạy WAC; không tự chọn một giá để ghi đè giá kia.");
        }
        BigDecimal remaining = receiptAmount;
        for (int i = 0; i < allocations.size(); i++) {
            ObjectNode allocation = allocations.get(i);
            BigDecimal q = lotQuantity(allocation, line);
            BigDecimal allocationFactor = q.divide(required(allocation, "quantity", "lot_transaction"), MC);
            Lot old = lotStates.getOrDefault(number(allocation, "lot_id"), new Lot(ZERO, ZERO, ZERO));
            BigDecimal layerCost = old.cost();
            BigDecimal issueCost = layerCost;
            BigDecimal inventoryCost = layerCost;
            BigDecimal amount;
            if (increase && !cancel(header)) {
                amount = i == allocations.size() - 1 ? remaining : receiptAmount.multiply(q).divide(quantity, MC);
                if (amount.signum() < 0 || amount.compareTo(remaining) > 0) {
                throw fail(header, line, "ACCOUNTING_ALLOCATION",
                        "Sai số làm tròn khiến phân bổ vượt tiền dòng; cần đối soát tỷ lệ/số dòng kế toán.");
            }
            remaining = remaining.subtract(amount);
                layerCost = amount.divide(q, MC);
                issueCost = layerCost;
                inventoryCost = layerCost;
            } else if (cancel(header)) {
                original(header, line);
                String sourceKey = number(line, "ref_id") + ":" + number(allocation, "lot_id");
                Valuation original = moneySources.get(sourceKey);
                if (original == null) {
                    throw fail(header, line, "REVERSAL_LOT_REFERENCE", "Dòng đảo không có phân bổ cùng lô ở nguồn.");
                }
                BigDecimal reversed = reversedQuantities.merge(sourceKey, q, BigDecimal::add);
                if (reversed.compareTo(original.quantity()) > 0) {
                    throw fail(header, line, "REVERSAL_DUPLICATE", "Tổng lượng đảo lô vượt lượng gốc, có thể trùng chứng từ đảo.");
                }
                issueCost = original.actual().divide(original.quantity(), MC);
                inventoryCost = original.inventory().divide(original.quantity(), MC);
                amount = q.multiply(inventoryCost);
                // Giá lớp lô độc lập với giá GI WAC: hoàn lô bằng giá nguồn layer đã replay.
                layerCost = sourceLayerCost(header, line, allocation, old);
            } else {
                boolean averageIssue = "MOVING_AVERAGE".equals(method) && !isReturn(header) && !adjust(header);
                if (averageIssue) {
                    issueCost = siteState(site(line, allocation)).averageCost();
                    inventoryCost = issueCost;
                } else if ("MANUAL_SPECIFIC_COST".equals(method)) {
                    issueCost = correctedManualPrices.getOrDefault(id(line),
                            required(allocation, "unit_cost", "lot_transaction").divide(allocationFactor, MC));
                    // Giá tay dương là input độc lập. Giá 0/null là fallback theo lớp lô, không là giá xuất 0.
                    if (issueCost.signum() == 0) {
                        issueCost = layerCost;
                    }
                }
                if ("NO_COST".equals(method)) {
                    issueCost = ZERO;
                    inventoryCost = ZERO;
                }
                amount = q.multiply(inventoryCost);
            }
            BigDecimal actualAmount = q.multiply(issueCost);
            actual = actual.add(actualAmount);
            inventory = inventory.add(amount);
            String moneyKey = id(line) + ":" + number(allocation, "lot_id");
            Valuation prior = moneySources.getOrDefault(moneyKey, new Valuation(ZERO, ZERO, ZERO));
            moneySources.put(moneyKey, new Valuation(prior.quantity().add(q),
                    prior.actual().add(actualAmount), prior.inventory().add(amount)));
            move(header, line, allocation, q, increase, layerCost, amount, false);
            if (id(allocation) > 0) {
                lotActualAmounts.put(id(allocation), actualAmount);
                if (!periodic) {
                    rows.money("lot_transaction", allocation, "unit_cost", issueCost.multiply(allocationFactor));
                    rows.money("lot_transaction", allocation, "unit_cost_at_time", inventoryCost.multiply(allocationFactor));
                }
            }
        }
        if (periodic) {
            // Phục hồi ledger vật lý/WAC theo layer; tiền phiếu/lô kỳ là snapshot độc lập do pipeline kỳ sở hữu.
            actual = required(line, "total_amount", "inv_transaction");
        }
        valuations.put(id(line), new Valuation(quantity, actual, inventory));
        if (!periodic) {
            rows.money("inv_transaction", line, "unit_cost", actual.divide(required(line, "quantity", "inv_transaction"), MC));
            rows.money("inv_transaction", line, "total_amount", actual);
        }
        if ("MANUAL_SPECIFIC_COST".equals(method)) {
            BigDecimal variance = actual.subtract(inventory);
            rows.money("inv_transaction", line, "cost_variance_amount", cancel(header) ? variance.negate() : variance);
        }
        markValued(line);
    }

    /**
     * Hủy toàn bộ GI tại đúng thời điểm hiệu lực là một cặp trung hòa. Chỉ nhận cặp
     * đã hủy, đủ dòng/lô và duy nhất một lần đảo; không áp dụng hủy khác thời điểm.
     * Giữ giá nguồn của cặp triệt tiêu, không để việc hoàn trước làm thay WAC của phiếu khác.
     */
    private Map<Long, ObjectNode> sameInstantIssueReversals(List<ObjectNode> ordered) {
        Map<Long, List<ObjectNode>> references = new HashMap<>();
        for (ObjectNode header : ordered) {
            if (cancel(header)) {
                for (ObjectNode line : transactions.getOrDefault(id(header), List.of())) {
                    references.computeIfAbsent(number(line, "ref_id"), ignored -> new ArrayList<>()).add(line);
                }
            }
        }
        Map<Long, ObjectNode> pairs = new HashMap<>();
        for (ObjectNode source : ordered) {
            if (!source.path("canceled").asBoolean(false) || cancel(source) || increase(source)
                    || transfer(source) || adjust(source) || isReturn(source)
                    || !text(source, "transaction").toUpperCase(Locale.ROOT).startsWith("GI")) {
                continue;
            }
            List<ObjectNode> lines = transactions.getOrDefault(id(source), List.of()).stream()
                    .filter(line -> itemIds.contains(number(line, "item_id"))).toList();
            ObjectNode reversal = null;
            for (ObjectNode line : lines) {
                List<ObjectNode> linked = references.getOrDefault(id(line), List.of());
                for (ObjectNode reverseLine : linked) {
                    ObjectNode candidate = headers.get(number(reverseLine, "inv_header_id"));
                    if (time(source, "trans_date").equals(time(candidate, "trans_date"))) {
                        if (reversal != null && id(reversal) != id(candidate)) {
                            throw fail(source, line, "NEUTRAL_REVERSAL_DUPLICATE", "Có nhiều phiếu đảo cùng thời điểm.");
                        }
                        reversal = candidate;
                    }
                }
            }
            if (reversal == null) {
                continue;
            }
            if (!text(reversal, "ref_code").equals(text(source, "code"))
                    || !text(reversal, "currency").equals(text(source, "currency"))
                    || !increase(reversal) || transfer(reversal) || adjust(reversal)) {
                throw error("NEUTRAL_REVERSAL_SOURCE", "inv_header", reversal, "Phiếu đảo không khớp nguồn GI/tiền tệ.");
            }
            List<ObjectNode> reverseLines = transactions.getOrDefault(id(reversal), List.of()).stream()
                    .filter(line -> itemIds.contains(number(line, "item_id"))).toList();
            if (lines.size() != reverseLines.size()) {
                throw error("NEUTRAL_REVERSAL_LINES", "inv_header", reversal, "Cặp hủy cùng thời điểm thiếu hoặc thừa dòng.");
            }
            for (ObjectNode line : lines) {
                List<ObjectNode> linked = references.getOrDefault(id(line), List.of());
                if (linked.size() != 1 || number(linked.getFirst(), "inv_header_id") != id(reversal)) {
                    throw fail(source, line, "NEUTRAL_REVERSAL_DUPLICATE", "Nguồn phải có duy nhất một dòng đảo đủ lượng.");
                }
                ObjectNode reverseLine = linked.getFirst();
                for (String field : List.of("item_id", "site_id", "warehouse_id", "location_id")) {
                    if (number(line, field) != number(reverseLine, field)) {
                        throw fail(source, line, "NEUTRAL_REVERSAL_BUCKET", "Dòng đảo khác hàng/site/kho/vị trí nguồn.");
                    }
                }
                equal(source, line, baseQuantity(line), baseQuantity(reverseLine), "Lượng đảo khác lượng nguồn.");
                equal(source, line, required(line, "quantity", "inv_transaction"),
                        required(reverseLine, "quantity", "inv_transaction"), "Lượng dòng đảo khác nguồn.");
                if (!text(line, "unit").equals(text(reverseLine, "unit"))
                        || !method(line).equals(method(reverseLine)) || !METHODS.contains(method(line))
                        && !preservedPeriod(line)) {
                    throw fail(source, line, "NEUTRAL_REVERSAL_BASIS", "Khác đơn vị hoặc phương pháp giá của cặp hủy.");
                }
                equal(source, line, required(line, "total_amount", "inv_transaction"),
                        required(reverseLine, "total_amount", "inv_transaction"), "Tiền nguồn và đảo không triệt tiêu.");
            }
            pairs.put(id(source), reversal);
        }
        return pairs;
    }

    private void replayNeutralIssue(ObjectNode source, ObjectNode reversal) {
        Map<Long, ObjectNode> reverseLines = transactions.getOrDefault(id(reversal), List.of()).stream()
                .filter(line -> itemIds.contains(number(line, "item_id")))
                .collect(Collectors.toMap(line -> number(line, "ref_id"), Function.identity()));
        for (ObjectNode line : transactions.getOrDefault(id(source), List.of())) {
            if (!itemIds.contains(number(line, "item_id"))) {
                continue;
            }
            ObjectNode reverseLine = reverseLines.get(id(line));
            List<ObjectNode> originals = allocations(source, line);
            List<ObjectNode> returned = allocations(reversal, reverseLine);
            Map<Long, List<ObjectNode>> originalLots = originals.stream()
                    .collect(Collectors.groupingBy(allocation -> number(allocation, "lot_id")));
            Map<Long, List<ObjectNode>> returnedLots = returned.stream()
                    .collect(Collectors.groupingBy(allocation -> number(allocation, "lot_id")));
            if (!originalLots.keySet().equals(returnedLots.keySet())
                    || originals.size() != originalLots.size() || returned.size() != returnedLots.size()) {
                throw fail(source, line, "NEUTRAL_REVERSAL_LOTS", "Cặp hủy phải ánh xạ duy nhất từng lô nguồn và lô đảo.");
            }
            BigDecimal quantity = baseQuantity(line);
            BigDecimal total = required(line, "total_amount", "inv_transaction");
            if (quantity.signum() <= 0 || total.signum() < 0
                    || "NO_COST".equals(method(line)) && total.signum() != 0) {
                throw fail(source, line, "NEUTRAL_REVERSAL_VALUE", "Lượng hoặc giá trị cặp hủy không hợp lệ.");
            }
            BigDecimal allocated = ZERO;
            BigDecimal remaining = total;
            for (int index = 0; index < originals.size(); index++) {
                ObjectNode original = originals.get(index);
                ObjectNode returnedLot = returnedLots.get(number(original, "lot_id")).getFirst();
                BigDecimal q = lotQuantity(original, line);
                equal(source, line, q, lotQuantity(returnedLot, reverseLine), "Lượng đảo lô khác nguồn.");
                if (q.signum() <= 0) {
                    throw fail(source, line, "NEUTRAL_REVERSAL_VALUE", "Phân bổ cặp hủy phải có lượng dương.");
                }
                BigDecimal amount = index == originals.size() - 1 ? remaining : total.multiply(q).divide(quantity, MC);
                remaining = remaining.subtract(amount);
                if (amount.signum() < 0 || remaining.signum() < 0) {
                    throw fail(source, line, "NEUTRAL_REVERSAL_VALUE", "Phân bổ tiền cặp hủy vượt tiền dòng.");
                }
                Lot old = lotStates.getOrDefault(number(original, "lot_id"), new Lot(ZERO, ZERO, ZERO));
                BigDecimal layerCost = old.quantity().signum() > 0 ? old.cost() : amount.divide(q, MC);
                // Hoàn rồi trừ ngay trong cùng kế hoạch; giữ cả hai history, không cho
                // movement khác xen vào và không bỏ kiểm âm cho bất kỳ phiếu thường nào.
                move(reversal, reverseLine, returnedLot, q, true, layerCost, amount, false);
                move(source, line, original, q, false, layerCost, amount, false);
                lotActualAmounts.put(id(original), amount);
                lotActualAmounts.put(id(returnedLot), amount);
                allocated = allocated.add(q);
            }
            equal(source, line, allocated, quantity, "Tổng lượng lô cặp hủy khác lượng dòng.");
            valuations.put(id(line), new Valuation(quantity, total, total));
            valuations.put(id(reverseLine), new Valuation(quantity, total, total));
            neutralIssueTransactions.add(id(line));
            neutralIssueTransactions.add(id(reverseLine));
        }
    }

    private void replayValueOnlyAdjustment(ObjectNode header, ObjectNode line) {
        List<ObjectNode> allocations = allocations(header, line);
        // Lượng 0 không tạo được trọng số chia tiền. Chỉ chấp nhận nguồn gắn duy nhất một lô rõ ràng.
        if (allocations.size() != 1 || required(allocations.getFirst(), "quantity", "lot_transaction").signum() != 0) {
            throw fail(header, line, "VALUE_ONLY_ALLOCATION", "Điều chỉnh giá trị lượng 0 cần duy nhất một phân bổ lô lượng 0; "
                    + "không tự chia thành tiền theo tỷ lệ lượng bằng 0.");
        }
        ObjectNode allocation = allocations.getFirst();
        ObjectNode item = items.get(number(line, "item_id"));
        if (!text(line, "unit").equalsIgnoreCase(text(item, "unit"))
                || !text(allocation, "unit").equalsIgnoreCase(text(item, "unit"))) {
            throw fail(header, line, "VALUE_ONLY_UNIT", "Điều chỉnh giá trị lượng 0 cần đơn vị gốc đã xác nhận, "
                    + "không chia base_quantity/quantity bằng 0 để suy quy đổi.");
        }
        BigDecimal amount = required(line, "total_amount", "inv_transaction");
        Lot old = lotStates.getOrDefault(number(allocation, "lot_id"), new Lot(ZERO, ZERO, ZERO));
        if (old.quantity().signum() <= 0 && amount.signum() != 0) {
            throw fail(header, line, "VALUE_ONLY_EMPTY_LOT", "Lô không còn lượng tại ngày điều chỉnh giá trị; "
                    + "cần đối soát nguồn và ngày, không sinh tiền trên tồn rỗng.");
        }
        BigDecimal layerCost = old.cost();
        if (increase(header) && decimal(allocation, "unit_cost") != null && value(allocation, "unit_cost").signum() > 0) {
            layerCost = value(allocation, "unit_cost");
        }
        // Theo AdjustCalculationHandler: quantity không đổi, Site cộng/trừ totalAmount;
        // ADJ-IN có giá dương reset layer; ADJ-OUT giữ nguyên giá lớp lô. Không reprice tiền hóa đơn.
        move(header, line, allocation, ZERO, increase(header), layerCost, amount, false);
        lotActualAmounts.put(id(allocation), amount);
        valuations.put(id(line), new Valuation(ZERO, amount, amount));
        markValued(line);
    }

    private void replayTransfer(ObjectNode header, ObjectNode line, List<ObjectNode> allocations, BigDecimal quantity) {
        if (cancel(header)) {
            throw fail(header, line, "TRANSFER_REVERSAL_LINK", "Điều chuyển đảo cần đối soát cặp nguồn gốc "
                    + "và lineage trước khi định giá; chưa ghi dữ liệu.");
        }
        Map<String, List<ObjectNode>> pairs = allocations.stream().collect(Collectors.groupingBy(
                a -> text(a, "ref_code"), LinkedHashMap::new, Collectors.toList()));
        BigDecimal totalQuantity = ZERO;
        BigDecimal totalAmount = ZERO;
        List<TransferReceipt> receipts = new ArrayList<>();
        for (Map.Entry<String, List<ObjectNode>> pair : pairs.entrySet()) {
            List<ObjectNode> sources = pair.getValue().stream().filter(a -> "source".equalsIgnoreCase(text(a, "ref_type"))).toList();
            List<ObjectNode> targets = pair.getValue().stream().filter(a -> "target".equalsIgnoreCase(text(a, "ref_type"))).toList();
            if (pair.getKey().isBlank() || sources.isEmpty() || targets.isEmpty()) {
                throw fail(header, line, "TRANSFER_PAIR", "Thiếu ref_code hoặc một vế SOURCE/TARGET của cặp điều chuyển.");
            }
            BigDecimal sourceQty = sources.stream().map(a -> lotQuantity(a, line)).reduce(ZERO, BigDecimal::add);
            BigDecimal targetQty = targets.stream().map(a -> lotQuantity(a, line)).reduce(ZERO, BigDecimal::add);
            equal(header, line, sourceQty, targetQty, "Hai vế điều chuyển không cân lượng.");
            BigDecimal amount = ZERO;
            Map<Long, BigDecimal> sameBucketAmounts = new HashMap<>();
            Set<Long> targetSites = targets.stream().map(a -> id(site(line, a))).collect(Collectors.toSet());
            for (ObjectNode source : sources) {
                Lot old = lotStates.getOrDefault(number(source, "lot_id"), new Lot(ZERO, ZERO, ZERO));
                BigDecimal q = lotQuantity(source, line);
                BigDecimal transferred = q.multiply(old.cost());
                amount = amount.add(transferred);
                ObjectNode sourceSite = site(line, source);
                BigDecimal siteAmount = q.multiply(siteState(sourceSite).averageCost());
                if (targetSites.contains(id(sourceSite))) {
                    sameBucketAmounts.merge(id(sourceSite), siteAmount, BigDecimal::add);
                }
                move(header, line, source, q, false, old.cost(), siteAmount, true);
                if (!preservedPeriod(line)) {
                    rows.money("lot_transaction", source, "unit_cost", old.cost());
                    rows.money("lot_transaction", source, "unit_cost_at_time", old.cost());
                }
                lotActualAmounts.put(id(source), transferred);
            }
            BigDecimal carriedCost = amount.divide(targetQty, MC);
            for (ObjectNode target : targets) {
                BigDecimal q = lotQuantity(target, line);
                BigDecimal siteAmount = q.multiply(carriedCost);
                BigDecimal neutral = sameBucketAmounts.get(id(site(line, target)));
                if (neutral != null) {
                    siteAmount = neutral.multiply(q).divide(targetQty, MC);
                }
                receipts.add(new TransferReceipt(target, q, carriedCost, siteAmount));
            }
            totalQuantity = totalQuantity.add(sourceQty);
            totalAmount = totalAmount.add(amount);
        }
        // Cùng thứ tự runtime/history: gom giảm SOURCE của dòng trước mọi tăng TARGET.
        // Xen SOURCE/TARGET theo từng ref_code làm available của history gộp sai khi có nhiều cặp.
        for (TransferReceipt receipt : receipts) {
            move(header, line, receipt.allocation(), receipt.quantity(), true, receipt.cost(), receipt.siteAmount(), true);
            if (!preservedPeriod(line)) {
                rows.money("lot_transaction", receipt.allocation(), "unit_cost", receipt.cost());
                rows.money("lot_transaction", receipt.allocation(), "unit_cost_at_time", receipt.cost());
            }
            lotActualAmounts.put(id(receipt.allocation()), receipt.quantity().multiply(receipt.cost()));
        }
        equal(header, line, totalQuantity, quantity, "Lượng SOURCE của TRANSFER khác dòng phiếu.");
        BigDecimal actual = preservedPeriod(line) ? required(line, "total_amount", "inv_transaction") : totalAmount;
        valuations.put(id(line), new Valuation(quantity, actual, totalAmount));
        if (!preservedPeriod(line)) {
            rows.money("inv_transaction", line, "unit_cost", totalAmount.divide(required(line, "quantity", "inv_transaction"), MC));
            rows.money("inv_transaction", line, "total_amount", totalAmount);
        }
        markValued(line);
    }

    private void move(ObjectNode header, ObjectNode line, ObjectNode allocation, BigDecimal q, boolean increase,
                      BigDecimal layerCost, BigDecimal siteAmount, boolean transfer) {
        long lotId = number(allocation, "lot_id");
        ObjectNode master = rows.get("lot_master", lotId);
        if (number(master, "item_id") != number(line, "item_id")
                || number(master, "warehouse_id") != number(allocation, "warehouse_id")
                || number(master, "site_id") != number(allocation, "site_id")
                || number(master, "location_id") != number(allocation, "location_id")) {
            throw fail(header, line, "LOT_BUCKET", "Lô " + lotId + " khác hàng/kho/nhà máy/vị trí của movement.");
        }
        Lot before = lotStates.getOrDefault(lotId, new Lot(ZERO, ZERO, ZERO));
        BigDecimal afterQty = increase ? before.quantity().add(q) : before.quantity().subtract(q);
        if (afterQty.signum() < 0) {
            throw fail(header, line, "NEGATIVE_LOT", "Lô " + lotId + " thiếu tồn tại ngày nghiệp vụ "
                    + text(header, "trans_date") + ": trước=" + before.quantity() + ", giảm=" + q + ", sau=" + afterQty);
        }
        BigDecimal afterAmount;
        if (increase && adjust(header)) {
            afterAmount = afterQty.multiply(layerCost);
        } else {
            afterAmount = increase ? before.amount().add(q.multiply(layerCost))
                    : before.amount().subtract(q.multiply(layerCost));
        }
        if (afterQty.signum() == 0) {
            if (money(afterAmount).signum() != 0) {
                throw fail(header, line, "EMPTY_LOT_VALUE", "Lô " + lotId + " hết lượng nhưng còn tiền " + afterAmount
                        + ". Cần đối soát lớp giá; không ép tiền về 0 để chạy tiếp.");
            }
            afterAmount = ZERO;
        }
        if (afterAmount.signum() < 0) {
            throw fail(header, line, "NEGATIVE_LOT_VALUE", "Giá trị lớp lô " + lotId + " âm sau movement.");
        }
        BigDecimal afterCost = afterQty.signum() == 0 ? layerCost : afterAmount.divide(afterQty, MC);
        lotStates.put(lotId, new Lot(afterQty, afterCost, afterAmount));
        ObjectNode site = site(line, allocation);
        WacCalculator.State siteBefore = siteState(site);
        if (!increase && siteBefore.quantity().compareTo(q) == 0
                && money(siteBefore.amount().subtract(siteAmount)).signum() != 0) {
            throw fail(header, line, "EMPTY_WAC_VALUE", "Bucket giá " + id(site)
                    + " hết lượng nhưng tiền movement " + siteAmount + " khác số dư " + siteBefore.amount()
                    + ". Cần đối soát bridge giá, không xóa chênh lệch khi hết tồn.");
        }
        WacCalculator.State siteAfter;
        try {
            siteAfter = increase ? WacCalculator.increaseAmount(siteBefore, q, siteAmount)
                    : WacCalculator.decreaseAmount(siteBefore, q, siteAmount);
        } catch (IllegalArgumentException failure) {
            throw fail(header, line, "NEGATIVE_WAC", "Bucket giá " + id(site) + " không thể replay: "
                    + "lượng trước=" + siteBefore.quantity() + ", tiền trước=" + siteBefore.amount()
                    + ", lượng movement=" + q + ", tiền movement=" + siteAmount + ". " + failure.getMessage());
        }
        BigDecimal lastBefore = siteLastCosts.getOrDefault(id(site), ZERO);
        BigDecimal lastAfter = increase && !transfer && !cancel(header) ? layerCost : lastBefore;
        siteStates.put(id(site), siteAfter);
        siteLastCosts.put(id(site), lastAfter);
        events.add(new Event(id(header), id(line), id(allocation), lotId, id(site), increase ? "INCREASE" : "DECREASE", q,
                layerCost, q.multiply(layerCost), before.quantity(), before.cost(), before.amount(), afterQty,
                siteBefore, siteAfter, lastBefore, lastAfter));
        String sourceKey = id(line) + ":" + lotId;
        Valuation previous = layerSources.getOrDefault(sourceKey, new Valuation(ZERO, ZERO, ZERO));
        layerSources.put(sourceKey, new Valuation(previous.quantity().add(q),
                previous.actual().add(q.multiply(layerCost)), ZERO));
    }

    private void masters() {
        for (Map.Entry<Long, Lot> entry : lotStates.entrySet()) {
            ObjectNode master = rows.get("lot_master", entry.getKey());
            Lot state = entry.getValue();
            requireEqual(master, "available", state.quantity(), "lot_master");
            rows.money("lot_master", master, "unit_cost", state.cost());
            rows.money("lot_master", master, "total_amount", state.amount());
        }
        for (Map.Entry<Long, WacCalculator.State> entry : siteStates.entrySet()) {
            ObjectNode master = rows.get("item_site", entry.getKey());
            requireEqual(master, "available", entry.getValue().quantity(), "item_site");
            rows.money("item_site", master, "average_cost", entry.getValue().averageCost());
            rows.money("item_site", master, "last_cost", siteLastCosts.get(entry.getKey()));
        }
        // Kho giữ toàn bộ lượng/reservation. Đối soát tổng vật lý theo đúng location, không gán giá WAC vào on_hand.
        Map<String, BigDecimal> physical = new HashMap<>();
        for (Map.Entry<Long, Lot> entry : lotStates.entrySet()) {
            ObjectNode lot = rows.get("lot_master", entry.getKey());
            physical.merge(warehouseKey(lot), entry.getValue().quantity(), BigDecimal::add);
        }
        for (ObjectNode warehouse : rows.all("item_warehouse")) {
            if (active(warehouse)) {
                requireEqual(warehouse, "on_hand", physical.getOrDefault(warehouseKey(warehouse), ZERO), "item_warehouse");
                requireEqual(warehouse, "available", value(warehouse, "on_hand")
                        .subtract(value(warehouse, "allocated")), "item_warehouse");
            }
        }
    }

    /** Gom kế toán một lần theo transaction, chia tiền trong RAM rồi cộng tổng header; repository chốt batch sau cùng. */
    private void accountingAndHeaders() {
        Map<Long, List<ObjectNode>> accountings = rows.all("inv_accounting").stream().filter(this::active)
                .collect(Collectors.groupingBy(a -> number(a, "inv_transaction_id")));
        Set<Long> touchedHeaders = new HashSet<>();
        // Dòng đã được sửa trực tiếp có thể không còn delta giá trong calculator, nhưng tổng phiếu
        // và Nợ/Có vẫn đang giữ tiền cũ. Đối soát mọi dòng đã replay, không chỉ rows có patch giá.
        for (Long transactionId : valuations.keySet()) {
            ObjectNode line = rows.get("inv_transaction", transactionId);
            ObjectNode header = headers.get(number(line, "inv_header_id"));
            List<ObjectNode> pair = accountings.getOrDefault(transactionId, List.of());
            // Runtime không hạch toán điều chuyển cùng site; kiểm từng ref_code, không so tập site toàn phiếu.
            if (pair.isEmpty() && (sameSiteTransfer(header, line)
                    || ("NO_COST".equals(method(line)) || preservedPeriod(line))
                    && value(line, "total_amount").signum() == 0)) {
                touchedHeaders.add(id(header));
                continue;
            }
            pair = primaryAccounting(header, line, pair);
            if (pair.stream().anyMatch(a -> text(a, "accounting").isBlank() || !text(a, "ref_type").isBlank()
                    || !Set.of("DEBIT", "CREDIT").contains(text(a, "type").toUpperCase(Locale.ROOT)))) {
                throw fail(header, line, "ACCOUNTING_BASIS", "Có row kế toán thiếu tài khoản hoặc thuộc basis riêng (COGS/variance/thuế). "
                        + "Cần đối soát policy; không gán tiền actual vào mọi row.");
            }
            List<ObjectNode> debits = pair.stream().filter(a -> "DEBIT".equalsIgnoreCase(text(a, "type")))
                    .sorted(Comparator.comparingLong(RevalueRows::id)).toList();
            List<ObjectNode> credits = pair.stream().filter(a -> "CREDIT".equalsIgnoreCase(text(a, "type")))
                    .sorted(Comparator.comparingLong(RevalueRows::id)).toList();
            int sign = accountingSign(header, line, pair);
            BigDecimal oldDebit = debits.stream().map(a -> value(a, "amount").abs()).reduce(ZERO, BigDecimal::add);
            BigDecimal oldCredit = credits.stream().map(a -> value(a, "amount").abs()).reduce(ZERO, BigDecimal::add);
            if (debits.isEmpty() || credits.isEmpty() || money(oldDebit).compareTo(money(oldCredit)) != 0) {
                throw fail(header, line, "ACCOUNTING_STRUCTURE", "Cặp/phân bổ Nợ/Có thiếu hoặc lệch tiền: Nợ=" + oldDebit + ", Có=" + oldCredit);
            }
            BigDecimal target = required(line, "total_amount", "inv_transaction");
            // PERIOD giữ giá/thành tiền nguồn. Chỉ đồng bộ Nợ/Có theo chính tiền đã lưu, không chốt lại giá kỳ.
            distributeAccounting(header, line, debits, oldDebit, target, sign);
            distributeAccounting(header, line, credits, oldCredit, target, sign);
            touchedHeaders.add(id(header));
        }
        // Danh sách transactions đã index cả dòng khác hàng trong cùng phiếu, tránh query SUM từng header.
        for (Long headerId : touchedHeaders) {
            BigDecimal total = transactions.getOrDefault(headerId, List.of()).stream()
                    .map(t -> required(t, "total_amount", "inv_transaction")).reduce(ZERO, BigDecimal::add);
            rows.money("inv_header", headers.get(headerId), "total_amount", total);
        }
    }

    private boolean sameSiteTransfer(ObjectNode header, ObjectNode line) {
        if (!transfer(header)) {
            return false;
        }
        Map<String, List<ObjectNode>> pairs = allocations(header, line).stream()
                .collect(Collectors.groupingBy(row -> text(row, "ref_code")));
        return !pairs.isEmpty() && pairs.entrySet().stream().allMatch(entry -> {
            Set<Long> sources = entry.getValue().stream()
                    .filter(row -> "source".equalsIgnoreCase(text(row, "ref_type")))
                    .map(row -> number(row, "site_id")).collect(Collectors.toSet());
            Set<Long> targets = entry.getValue().stream()
                    .filter(row -> "target".equalsIgnoreCase(text(row, "ref_type")))
                    .map(row -> number(row, "site_id")).collect(Collectors.toSet());
            return !entry.getKey().isBlank() && sources.size() == 1 && !sources.contains(0L)
                    && sources.equals(targets);
        });
    }

    private List<ObjectNode> primaryAccounting(ObjectNode header, ObjectNode line, List<ObjectNode> pair) {
        List<ObjectNode> cogs = pair.stream().filter(row -> "COGS".equals(text(row, "ref_type"))).toList();
        if (!cogs.isEmpty()) {
            // COGS của ADJ lấy từ adjustCogsDiffAmount nhập riêng. Chỉ đối soát và giữ nguyên cặp này.
            boolean valid = cogs.size() == 2 && cogs.stream().allMatch(row -> !text(row, "accounting").isBlank()
                    && decimal(row, "amount") != null)
                    && cogs.stream().filter(row -> "DEBIT".equalsIgnoreCase(text(row, "type"))).count() == 1
                    && cogs.stream().filter(row -> "CREDIT".equalsIgnoreCase(text(row, "type"))).count() == 1
                    && value(cogs.getFirst(), "amount").compareTo(value(cogs.getLast(), "amount")) == 0
                    && (value(cogs.getFirst(), "amount").signum() == 0 || repairBackdatedTimeline && adjust(header));
            if (!valid) {
                throw fail(header, line, "ACCOUNTING_BASIS", "Cặp Nợ/Có COGS thiếu, lệch tiền hoặc chưa có quy tắc replay. "
                        + "Cần đối soát COGS, không gán tiền actual vào COGS.");
            }
        }
        return pair.stream().filter(row -> !"COGS".equals(text(row, "ref_type"))).toList();
    }

    private int accountingSign(ObjectNode header, ObjectNode line, List<ObjectNode> pair) {
        if (pair.stream().anyMatch(row -> decimal(row, "amount") == null)) {
            throw fail(header, line, "ACCOUNTING_VALUE_MISSING", "Có dòng kế toán thiếu amount; không thay NULL bằng 0.");
        }
        boolean negative = pair.stream().anyMatch(row -> value(row, "amount").signum() < 0);
        boolean positive = pair.stream().anyMatch(row -> value(row, "amount").signum() > 0);
        if (negative && (!cancel(header) || positive)) {
            throw fail(header, line, "ACCOUNTING_SIGN", "Tiền kế toán âm ở phiếu thường hoặc trộn hai quy ước dấu "
                    + "trong một phiếu đảo. Cần đối soát Nợ/Có, không tự lấy trị tuyệt đối để ghi tiếp.");
        }
        // ofDocumentCancel giữ loại Nợ/Có gốc và đảo dấu amount. Dữ liệu legacy dùng vế đảo dương
        // vẫn giữ quy ước đang có; khi toàn bộ bằng 0, phiếu đảo theo quy ước âm của writer runtime.
        return negative || cancel(header) && !positive ? -1 : 1;
    }

    /**
     * Một vế Nợ/Có nhận đúng tổng tiền dòng: theo movement lô hoặc tỷ lệ lịch sử và phần dư ở row cuối.
     * PERIOD lấy tiền đã lưu, không lấy giá layer mới; lỗi dimension/làm tròn dừng trước bất kỳ ghi DB nào.
     */
    private void distributeAccounting(ObjectNode header, ObjectNode line, List<ObjectNode> side,
                                      BigDecimal oldTotal, BigDecimal target, int sign) {
        BigDecimal remaining = money(target);
        boolean containsLot = side.stream().anyMatch(a -> number(a, "lot_transaction_id") > 0);
        if (containsLot && side.stream().anyMatch(a -> number(a, "lot_transaction_id") <= 0)) {
            throw fail(header, line, "ACCOUNTING_ALLOCATION",
                    "Trộn row kế toán gắn lô/không gắn lô trong một vế; cần đối soát dimension trước ghi.");
        }
        for (int i = 0; i < side.size(); i++) {
            ObjectNode accounting = side.get(i);
            long lotTransaction = number(accounting, "lot_transaction_id");
            BigDecimal amount;
            ObjectNode allocation = rows.find("lot_transaction", lotTransaction);
            if (lotTransaction > 0 && (!lotActualAmounts.containsKey(lotTransaction) || allocation == null
                    || number(allocation, "inv_transaction_id") != id(line))) {
                throw fail(header, line, "ACCOUNTING_LOT_REFERENCE", "Kế toán trỏ movement lô ngoài dòng đã replay.");
            }
            if (lotTransaction > 0 && !preservedPeriod(line)) {
                amount = lotActualAmounts.get(lotTransaction);
                if (amount == null) {
                    throw fail(header, line, "ACCOUNTING_LOT_REFERENCE", "Kế toán trỏ lot_transaction=" + lotTransaction
                            + " không thuộc movement đã replay. Cần đối soát liên kết.");
                }
                amount = money(amount);
            } else if (side.size() == 1 || preservedPeriod(line) && target.signum() == 0 && oldTotal.signum() == 0) {
                amount = remaining;
            } else {
                if (oldTotal.signum() == 0 || containsLot && !preservedPeriod(line)) {
                    throw fail(header, line, "ACCOUNTING_ALLOCATION", "Không có tỷ lệ phân bổ dương hoặc trộn row gắn lô/không gắn lô. "
                            + "Cần đối soát dimension trước ghi, không nhân tổng tiền vào từng vế.");
                }
                amount = i == side.size() - 1 ? remaining
                        : money(target.multiply(value(accounting, "amount").abs()).divide(oldTotal, MC));
            }
            if (amount.signum() < 0 || amount.compareTo(remaining) > 0) {
                throw fail(header, line, "ACCOUNTING_ALLOCATION",
                        "Sai số làm tròn khiến phân bổ vượt tiền dòng; cần đối soát tỷ lệ/số dòng kế toán.");
            }
            remaining = remaining.subtract(amount);
            rows.money("inv_accounting", accounting, "amount", sign < 0 ? amount.negate() : amount);
        }
        if (remaining.signum() != 0) {
            throw fail(header, line, "ACCOUNTING_ALLOCATION", "Tổng phân bổ Nợ/Có mới không khớp tiền dòng; chênh=" + remaining);
        }
    }

    private List<ObjectNode> allocations(ObjectNode header, ObjectNode line) {
        List<ObjectNode> source = lotsByTransaction.getOrDefault(id(line), List.of());
        List<ObjectNode> allocations = source.stream()
                .filter(a -> number(a, "inv_header_id") == id(header))
                .sorted(Comparator.comparingLong(RevalueRows::id)).toList();
        if (allocations.isEmpty()) {
            if (!receiptHistoryEvidence.isEmpty() && source.isEmpty() && cancel(header)) {
                ObjectNode reversal = InventoryRecoveryEvidence.postedCancellationAllocation(line,
                        rows.find("lot_master", number(line, "lot_id")),
                        receiptHistoryEvidence.getOrDefault(id(line), List.of()), baseQuantity(line), increase(header));
                if (reversal != null) {
                    // Chỉ RAM; original()/moneySources vẫn kiểm đúng dòng/lô nguồn và tổng lượng đảo phía dưới.
                    return List.of(reversal);
                }
            }
            if (!receiptHistoryEvidence.isEmpty() && source.isEmpty() && !cancel(header)
                    && text(header, "transaction").startsWith("GR")) {
                ObjectNode receipt = InventoryRecoveryEvidence.postedReceiptAllocation(line,
                        rows.find("lot_master", number(line, "lot_id")),
                        receiptHistoryEvidence.getOrDefault(id(line), List.of()), baseQuantity(line));
                if (receipt != null) {
                    return List.of(receipt);
                }
            }
            throw fail(header, line, "LOT_ALLOCATION_MISSING", "Thiếu lot_transaction đã posted; cần phục hồi phân bổ lô "
                    + "trước khi sửa tiền, không tự đoán lô hoặc sinh mã mới.");
        }
        return allocations;
    }

    private BigDecimal baseQuantity(ObjectNode line) {
        BigDecimal q = required(line, "quantity", "inv_transaction");
        if (q.signum() == 0) {
            throw error("ZERO_QUANTITY", "inv_transaction", line, "Dòng quantity=0 cần policy value-only riêng, không chia giá cho 0.");
        }
        ObjectNode item = items.get(number(line, "item_id"));
        if (item == null) {
            throw error("ITEM_MISSING", "inv_transaction", line, "Thiếu hàng hóa của dòng kho.");
        }
        if (text(line, "unit").equalsIgnoreCase(text(item, "unit"))) {
            return q;
        }
        BigDecimal base = decimal(line, "base_quantity");
        if (base == null || base.signum() <= 0 || !text(line, "base_unit").equalsIgnoreCase(text(item, "unit"))) {
            throw error("UNIT_SNAPSHOT_MISSING", "inv_transaction", line, "Thiếu base_quantity/base_unit lịch sử. "
                    + "Không lấy tỷ lệ Item hiện tại để sửa giá giao dịch cũ.");
        }
        return base;
    }

    private BigDecimal lotQuantity(ObjectNode allocation, ObjectNode line) {
        BigDecimal q = required(allocation, "quantity", "lot_transaction");
        if (q.signum() == 0) {
            throw error("ZERO_LOT_QUANTITY", "lot_transaction", allocation, "Movement lô phải có lượng dương.");
        }
        ObjectNode item = items.get(number(line, "item_id"));
        if (transfer(headers.get(number(line, "inv_header_id"))) || text(allocation, "unit").equalsIgnoreCase(text(item, "unit"))) {
            return q;
        }
        if (text(allocation, "unit").equalsIgnoreCase(text(line, "unit"))) {
            return q.multiply(baseQuantity(line)).divide(required(line, "quantity", "inv_transaction"), MC);
        }
        throw error("LOT_UNIT_MISMATCH", "lot_transaction", allocation, "Đơn vị movement không có snapshot quy đổi đủ chứng cứ.");
    }

    private ObjectNode site(ObjectNode line, ObjectNode allocation) {
        ObjectNode master = siteMasters.get(siteKey(number(line, "item_id"), companyPricing ? 0 : number(allocation, "site_id")));
        if (master == null) {
            throw error("SITE_MASTER_MISSING", "lot_transaction", allocation, "Thiếu item_site của bucket giá; phục hồi trước khi sửa tiền.");
        }
        return master;
    }

    private WacCalculator.State siteState(ObjectNode site) {
        return siteStates.getOrDefault(id(site), WacCalculator.opening(ZERO, ZERO));
    }

    private Valuation original(ObjectNode header, ObjectNode line) {
        Valuation original = valuations.get(number(line, "ref_id"));
        if (original == null) {
            throw fail(header, line, "REVERSAL_SOURCE", "Chứng từ đảo thiếu ref_id nguồn đã replay. "
                    + "Đối soát cả hai vế và thứ tự ngày; không lấy WAC hiện tại để đảo.");
        }
        return original;
    }

    private BigDecimal sourceLayerCost(ObjectNode header, ObjectNode line, ObjectNode allocation, Lot old) {
        long source = number(line, "ref_id");
        Valuation matched = layerSources.get(source + ":" + number(allocation, "lot_id"));
        if (matched == null) {
            throw fail(header, line, "REVERSAL_LOT_SOURCE", "Không tìm được lớp giá nguồn của dòng đảo.");
        }
        return matched.actual().divide(matched.quantity(), MC);
    }

    private void markValued(ObjectNode line) {
        ObjectNode data = object(line.get("data"));
        if (preservedPeriod(line)) {
            data.put("inventoryRecoveryEngine", ENGINE);
            data.put("inventoryRecoveryPeriodicPricing", "PRESERVED_PENDING_PERIOD_RUN");
        } else {
            data.put("inventoryRevaluationEngine", ENGINE);
        }
        data.put("inventoryRevaluationPricingMethod", method(line));
        if (buildWacPublication || repairBackdatedTimeline) {
            // Báo cáo tháng dùng bình quân của chính kho, không lấy WAC liên kho
            // của phiếu để làm tồn cuối kho âm tiền hoặc hết lượng còn treo tiền.
            data.put("inventoryWacMonthlyWarehouseAverage", true);
        }
        rows.json("inv_transaction", line, "data", data);
    }

    private boolean preservedPeriod(ObjectNode line) {
        return preservePeriodSnapshots && "AVERAGE_PERIOD".equals(method(line));
    }

    private boolean posted(ObjectNode header) {
        if (number(header, "status") != 1 && !canceledSourceHeaders.contains(id(header))) {
            return false;
        }
        String type = text(header, "transaction").toUpperCase(Locale.ROOT);
        if (type.startsWith("REQ-") || Set.of("PUT_AWAY", "PICKING").contains(type)) {
            return false;
        }
        if ("DOCUMENT-REPOST".equalsIgnoreCase(text(header, "ref_type"))) {
            throw error("REPOST_POLICY_UNRESOLVED", "inv_header", header,
                    "Chuỗi có DOCUMENT-REPOST đang thuộc luồng phát triển riêng. Cần đối soát policy đảo/ghi lại "
                            + "trước khi revalue; không tự áp như receipt hoặc GI thông thường.");
        }
        if (!(type.startsWith("GR") || type.startsWith("GI") || type.startsWith("TRANSFER")
                || type.startsWith("ADJ") || Set.of("INV-GR", "INV-GI", "SR", "SI").contains(type))) {
            throw error("MOVEMENT_TYPE_UNKNOWN", "inv_header", header,
                    "Loại chứng từ " + type + " chưa có policy movement. Đối soát luồng trước khi tính lại giá.");
        }
        ObjectNode data = object(header.get("data"));
        return !"RELEASED".equals(text(data, "wmsGiExecutionState"))
                && !"RELEASED".equals(text(data, "wmsTransferExecutionState"));
    }

    private Set<Long> canceledSourceHeaders() {
        Set<Long> result = new HashSet<>();
        // Writer hủy trực tiếp đánh dấu nguồn status=CANCELLED. Nguồn vẫn là movement lịch sử
        // nếu có chứng từ đảo đã duyệt tham chiếu đúng dòng/mã; không coi mọi status=4 là posted.
        for (ObjectNode reversal : headers.values()) {
            if (number(reversal, "status") != ApplicationConstants.STATUS_APPROVED || !cancel(reversal)) {
                continue;
            }
            for (ObjectNode line : transactions.getOrDefault(id(reversal), List.of())) {
                if (!itemIds.contains(number(line, "item_id"))) {
                    continue;
                }
                ObjectNode original = rows.find("inv_transaction", number(line, "ref_id"));
                ObjectNode source = original == null ? null : headers.get(number(original, "inv_header_id"));
                if (source != null && number(source, "status") == ApplicationConstants.STATUS_CANCELLED
                        && source.path("canceled").asBoolean(false)
                        && text(reversal, "ref_code").equals(text(source, "code"))) {
                    result.add(id(source));
                }
            }
        }
        return Set.copyOf(result);
    }

    private boolean active(ObjectNode row) {
        return number(row, "status") != 0;
    }

    private String method(ObjectNode line) {
        String method = text(line, "pricing_method");
        if (method.isBlank()) {
            throw error("PRICING_SNAPSHOT_MISSING", "inv_transaction", line,
                    "Thiếu snapshot pricing_method; không lấy phương pháp Item hiện tại để định giá quá khứ.");
        }
        return method.toUpperCase(Locale.ROOT);
    }

    private List<ObjectNode> orderedHeaders() {
        Map<Long, ObjectNode> candidates = headers.values().stream().filter(this::posted)
                .collect(Collectors.toMap(RevalueRows::id, header -> header));
        Map<Long, Set<Long>> dependencies = new HashMap<>();
        Map<Long, Set<Long>> followers = new HashMap<>();
        for (ObjectNode header : candidates.values()) {
            if (!cancel(header)) {
                continue;
            }
            for (ObjectNode line : transactions.getOrDefault(id(header), List.of())) {
                if (!itemIds.contains(number(line, "item_id"))) {
                    continue;
                }
                ObjectNode source = rows.find("inv_transaction", number(line, "ref_id"));
                ObjectNode sourceHeader = source == null ? null : candidates.get(number(source, "inv_header_id"));
                if (sourceHeader == null || date(sourceHeader).isAfter(date(header))) {
                    throw fail(header, line, "REVERSAL_SOURCE_ORDER", "Thiếu nguồn đã posted hoặc ngày đảo trước ngày nguồn.");
                }
                dependencies.computeIfAbsent(id(header), ignored -> new HashSet<>()).add(id(sourceHeader));
                followers.computeIfAbsent(id(sourceHeader), ignored -> new HashSet<>()).add(id(header));
            }
        }
        Comparator<ObjectNode> order = Comparator.comparing((ObjectNode h) -> date(h))
                .thenComparingInt(RevalueMovementPolicy::priority)
                .thenComparingLong(RevalueRows::id);
        PriorityQueue<ObjectNode> ready = new PriorityQueue<>(order);
        candidates.values().stream().filter(h -> dependencies.getOrDefault(id(h), Set.of()).isEmpty()).forEach(ready::add);
        List<ObjectNode> ordered = new ArrayList<>(candidates.size());
        while (!ready.isEmpty()) {
            ObjectNode next = ready.remove();
            ordered.add(next);
            for (Long follower : followers.getOrDefault(id(next), Set.of())) {
                Set<Long> waiting = dependencies.get(follower);
                waiting.remove(id(next));
                if (waiting.isEmpty()) {
                    ready.add(candidates.get(follower));
                }
            }
        }
        if (ordered.size() != candidates.size()) {
            throw error("MOVEMENT_DEPENDENCY_CYCLE", "inv_header", null,
                    "Các chứng từ nguồn/đảo tạo vòng phụ thuộc. Đối soát ref trước khi replay, không đổi ngày/ID để lách.");
        }
        return ordered;
    }

    private String siteKey(long item, long site) {
        return item + ":" + site;
    }

    private void version(ObjectNode row, Long expected, boolean required, String table) {
        if (required && expected == null || expected != null && expected != number(row, "version")) {
            throw error("VERSION_CONFLICT", table, row, "Version đã thay đổi hoặc chưa truyền expectedVersion. Chạy check lại.");
        }
    }

    private void equal(ObjectNode header, ObjectNode line, BigDecimal actual, BigDecimal expected, String message) {
        if (actual.compareTo(expected) != 0) {
            throw fail(header, line, "QUANTITY_MISMATCH", message + " Thực tế=" + actual + ", kỳ vọng=" + expected);
        }
    }

    private RuntimeException fail(ObjectNode header, ObjectNode line, String rule, String message) {
        ObjectNode item = items.get(number(line, "item_id"));
        return error(rule, "inv_transaction", line, "Phiếu " + text(header, "code") + ", ngày "
                + text(header, "trans_date") + ", hàng " + (item == null ? number(line, "item_id")
                : text(item, "code") + " (" + text(item, "name") + ")") + ": " + message);
    }

    private Map<Long, ObjectNode> index(Collection<ObjectNode> source) {
        return source.stream().collect(Collectors.toMap(RevalueRows::id, Function.identity()));
    }
}
