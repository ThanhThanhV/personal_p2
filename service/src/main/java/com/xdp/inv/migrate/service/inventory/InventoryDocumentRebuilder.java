package com.xdp.inv.migrate.service.inventory;

import com.xdp.inv.migrate.constant.MigrationConstants;
import com.xdp.inv.migrate.dto.wac.WacRecalculateRequest;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;

import java.math.BigDecimal;
import java.math.MathContext;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;

/**
 * Phục hồi master/history theo page chứng từ, cùng transaction WAC của caller.
 * Mỗi page: nạp nguồn và map bằng chứng -> vòng movement chỉ tính RAM -> ghi batch -> chuyển trang bằng keyset.
 * Không commit từng trang: gặp lỗi ở trang sau phải rollback cả workspace của request.
 */
final class InventoryDocumentRebuilder {

    private static final MathContext MONEY = MigrationConstants.DECIMAL_CONTEXT;
    private static final String INCREASE = MigrationConstants.Command.INCREASE;
    private static final String DECREASE = MigrationConstants.Command.DECREASE;
    private static final DateTimeFormatter LOT_DATE = DateTimeFormatter.ofPattern("yyyyMMdd", Locale.ROOT)
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private final NamedParameterJdbcTemplate jdbc;
    private final BiConsumer<String, List<Map<String, Object>>> writer;
    private final boolean clean;
    private final String catalog;
    private final Map<Long, Map<String, Object>> restoredLots = new LinkedHashMap<>();
    private final Map<Long, LotBalance> balances = new HashMap<>();
    private final Set<Long> restoredWarehouses = new HashSet<>();
    private final Set<Long> codeSequenceItems = new HashSet<>();
    private final Map<String, Long> codeSequences = new HashMap<>();

    InventoryDocumentRebuilder(NamedParameterJdbcTemplate jdbc,
                               BiConsumer<String, List<Map<String, Object>>> writer) {
        this(jdbc, writer, false);
    }

    InventoryDocumentRebuilder(NamedParameterJdbcTemplate jdbc,
                               BiConsumer<String, List<Map<String, Object>>> writer, boolean clean) {
        this(jdbc, writer, clean, "[]");
    }

    InventoryDocumentRebuilder(NamedParameterJdbcTemplate jdbc,
            BiConsumer<String, List<Map<String, Object>>> writer, boolean clean, String catalog) {
        this.jdbc = jdbc;
        this.writer = writer;
        this.clean = clean;
        this.catalog = catalog;
    }

    Map<String, Object> restore(Long companyId, String requester, WacRecalculateRequest request,
                               boolean warehouse, String filter, Map<String, Object> scopeParams) {
        return restorePages(companyId, requester, request, List.of(warehouse), filter, scopeParams)
                .get(warehouse);
    }

    Map<Boolean, Map<String, Object>> restoreBoth(Long companyId, String requester, WacRecalculateRequest request,
                                                String filter, Map<String, Object> scopeParams) {
        if (!clean) {
            throw new IllegalStateException("Chỉ dựng sạch toàn kỳ mới dùng chung page nguồn kho/lô.");
        }
        return restorePages(companyId, requester, request, List.of(true, false), filter, scopeParams);
    }

    private Map<Boolean, Map<String, Object>> restorePages(Long companyId, String requester,
            WacRecalculateRequest request, List<Boolean> sides, String filter, Map<String, Object> scopeParams) {
        Map<Boolean, long[]> counts = new LinkedHashMap<>();
        Map<Boolean, InventoryWorkspaceValidationException> failures = new LinkedHashMap<>();
        for (Boolean side : sides) {
            counts.put(side, new long[2]);
        }
        Timestamp afterDate = Timestamp.from(Instant.parse("0001-01-01T00:00:00Z"));
        long afterId = Long.MIN_VALUE;
        int afterOrder = -1;
        while (true) {
            Map<String, Object> params = new HashMap<>(scopeParams);
            params.put("companyId", companyId);
            params.put("mdItems", catalog);
            params.put("afterDate", afterDate);
            params.put("afterId", afterId);
            params.put("afterOrder", afterOrder);
            List<Map<String, Object>> headers = jdbc.queryForList(InventoryDocumentMovements.HEADERS, params);
            if (headers.isEmpty()) {
                break;
            }
            Map<String, Object> last = headers.getLast();
            afterDate = timestamp(last.get("trans_date"));
            afterId = id(last.get("id"));
            afterOrder = ((Number) last.get("movement_order")).intValue();
            params.put("headerIds", headers.stream().map(row -> id(row.get("id"))).toList());
            List<Map<String, Object>> source = jdbc.queryForList(InventoryDocumentMovements.rows(filter), params);
            if (source.isEmpty()) {
                continue;
            }
            // Giữ đúng một page nguồn trong RAM; hai cặp chuẩn hóa/resolve trên bản sao riêng, không đọc lại DB.
            for (Boolean side : sides) {
                if (failures.containsKey(side)) {
                    continue;
                }
                List<Map<String, Object>> rows = new ArrayList<>(source.size());
                for (Map<String, Object> row : source) {
                    rows.add(new LinkedHashMap<>(row));
                }
                try {
                    long[] page = restorePage(companyId, requester, request, side, new HashMap<>(params), rows);
                    counts.get(side)[0] += page[0];
                    counts.get(side)[1] += page[1];
                } catch (InventoryWorkspaceValidationException failure) {
                    if (sides.size() == 1) {
                        throw failure;
                    }
                    failures.put(side, failure);
                }
            }
        }
        if (!failures.isEmpty()) {
            List<Object> issues = new ArrayList<>();
            long total = 0;
            for (InventoryWorkspaceValidationException failure : failures.values()) {
                issues.addAll((List<?>) failure.getReport().get("issues"));
                total += ((Number) failure.getReport().get("totalErrors")).longValue();
            }
            throw new InventoryWorkspaceValidationException(Map.of("companyId", companyId, "targetTable", "migrate",
                    "readyToMerge", false, "totalErrors", total, "issues", issues));
        }
        Map<Boolean, Map<String, Object>> result = new LinkedHashMap<>();
        counts.forEach((side, count) -> result.put(side,
                Map.of("restoredMasters", count[0], "restoredHistories", count[1])));
        return result;
    }

    private long[] restorePage(Long companyId, String requester, WacRecalculateRequest request,
                               boolean warehouse, Map<String, Object> params, List<Map<String, Object>> rows) {
        String masterTable = warehouse ? "migrate_item_warehouse" : "migrate_lot_master";
        String historyTable = warehouse ? "migrate_item_warehouse_history" : "migrate_lot_history";
        String sourceHistory = warehouse ? "item_warehouse_history" : "lot_history";
        InventoryLotIdentityResolver resolver = clean && !warehouse ? new InventoryLotIdentityResolver(jdbc) : null;
        Map<Object, Map<String, Object>> parents = new HashMap<>();
        Set<Long> itemIds = new HashSet<>();
        Set<Long> lotIds = new HashSet<>();
        for (Map<String, Object> row : rows) {
            row.put("inventory_rebuild_clean", clean);
            row.put("source_quantity", row.get("quantity"));
            row.put("source_unit", row.get("unit"));
            normalize(row);
            if (!clean && !warehouse && row.get("lot_id") == null) {
                throw invalid(row, "thiếu lotId; không được tự ghép giao dịch với một lô khác");
            }
            itemIds.add(id(row.get("item_id")));
            if (row.get("lot_id") != null) {
                lotIds.add(id(row.get("lot_id")));
            }
        }
        params.put("itemIds", itemIds);
        params.put("lotIds", lotIds);
        String parentQuery = warehouse ? "SELECT " + (clean
                ? "id,company_id,item_id,site_id,warehouse_id,location_id,unit,available,on_hand,allocated,"
                    + "allocated_so,allocated_gi,allocated_transfer" : "*") + " FROM scm_inv_service." + masterTable
                + " WHERE company_id=:companyId AND item_id IN (:itemIds)"
                : "SELECT " + (clean
                    ? "m.id,m.company_id,m.item_id,m.site_id,m.warehouse_id,m.location_id,m.unit,"
                        + "m.quantity,m.available,"
                        + "m.unit_cost,m.total_amount,m.status,m.code,m.manufactured_at,m.expired_date,m.receiver_date,"
                        + "m.lot_catalog_id,m.lot_binding_id,m.inv_header_id,m.inv_transaction_id,TRUE"
                    : "m.*,(s.id IS NULL)")
                + " restored_from_documents FROM scm_inv_service.migrate_lot_master m"
                + (clean ? "" : " LEFT JOIN scm_inv_service.lot_master s ON s.company_id=m.company_id AND s.id=m.id")
                + " WHERE m.company_id=:companyId AND m."
                + (clean ? "item_id IN (:itemIds)" : "id IN (:lotIds)");
        for (Map<String, Object> parent : jdbc.queryForList(parentQuery, params)) {
            parents.put(parentKey(parent, warehouse), parent);
        }
        // Clean đã xóa workspace và keyset không lặp header: không đọc lại history rỗng ở từng page.
        Map<HistoryKey, Map<String, Object>> existing = clean ? Map.of() : historyIndex(jdbc.queryForList(
                "SELECT * FROM scm_inv_service." + historyTable
                        + " WHERE company_id=:companyId AND status=1 AND inv_header_id IN (:headerIds)", params),
                warehouse);
        // Clean chỉ giữ định danh gốc; old_data/snapshot JSON lớn không tham gia dựng lại từ chứng từ.
        String originalColumns = clean ? "id,inv_header_id,inv_transaction_id,item_id,site_id,warehouse_id,"
                + "location_id,command,action,"
                + (warehouse ? "item_warehouse_id,lot_transaction_id" : "lot_id") : "*";
        Map<HistoryKey, Map<String, Object>> original = historyIndex(jdbc.queryForList(
                "SELECT " + originalColumns + " FROM scm_inv_service." + sourceHistory
                        + " WHERE company_id=:companyId AND status=1 AND inv_header_id IN (:headerIds)", params),
                warehouse, !clean);
        Map<Object, Map<String, Object>> warehouseIdentity = new HashMap<>();
        if (clean && warehouse) {
            List<Map<String, Object>> sourceMasters = jdbc.queryForList("""
                    SELECT id,item_id,site_id,warehouse_id,location_id,unit FROM scm_inv_service.item_warehouse
                    WHERE company_id=:companyId AND item_id IN (:itemIds)
                    """, params);
            for (Map<String, Object> source : sourceMasters) {
                Object key = parentKey(source, true);
                if (warehouseIdentity.putIfAbsent(key, source) != null) {
                    throw InventoryRebuildProblems.failure(source, "inventory_migrate_master_identity_ambiguous",
                            Map.of("table", "item_warehouse"));
                }
            }
        }
        if (resolver != null) {
            resolver.prepare(companyId, rows, parents.values());
        }
        if (request.getMonths() != null && !request.getMonths().isEmpty()) {
            rows = rows.stream().filter(row -> request.getMonths()
                    .contains(row.get("trans_date").toString().substring(0, 7))).toList();
        }
        if (!warehouse) {
            if (lotIds.isEmpty()) {
                lotIds.add(-1L);
            }
            List<Map<String, Object>> conflicts = jdbc.queryForList("""
                    SELECT id FROM scm_inv_service.migrate_lot_master
                    WHERE id IN (:lotIds) AND company_id<>:companyId
                    UNION ALL SELECT id FROM scm_inv_service.lot_master
                    WHERE id IN (:lotIds) AND company_id<>:companyId
                    """, params);
            if (!conflicts.isEmpty()) {
                throw new IllegalStateException("Cannot rebuild lots: lotId belongs to another company");
            }
            loadCodeSequences(companyId, itemIds);
        }
        List<Map<String, Object>> newParents = new ArrayList<>();
        Map<HistoryKey, Map<String, Object>> candidates = new LinkedHashMap<>();
        Map<HistoryKey, List<Map<String, Object>>> links = new HashMap<>();
        Map<String, Map<String, Object>> transferSources = new HashMap<>();
        // Nguồn, metadata, mã lô và bằng chứng đã nạp theo tập; không thêm query/save vào vòng này.
        for (Map<String, Object> row : rows) {
            String command = direction(row);
            if (command == null) {
                throw invalid(row, "không xác định được chiều nhập/xuất hoặc phân bổ TRANSFER");
            }
            row.put("command", command);
            if (resolver != null) {
                resolver.resolve(row);
            }
            String transferKey = row.get("inv_header_id") + ":" + row.get("lot_ref_code");
            String side = Objects.toString(row.get("lot_ref_type"), "");
            if (MigrationConstants.PairSide.SOURCE.equalsIgnoreCase(side)) {
                transferSources.put(transferKey, row);
            } else if (MigrationConstants.PairSide.TARGET.equalsIgnoreCase(side)) {
                Map<String, Object> source = transferSources.get(transferKey);
                if (source != null) {
                    Map<String, Object> sourceLot = parents.get(parentKey(source, false));
                    for (String date : List.of("manufactured_at", "expired_date")) {
                        Object sourceDate = sourceLot == null ? source.get(date) : sourceLot.get(date);
                        if (row.get(date) == null && !Boolean.TRUE.equals(row.get("existing_lot_metadata"))) {
                            row.put(date, sourceDate);
                        }
                    }
                }
            }
            HistoryKey key = historyKey(row, warehouse);
            Map<String, Object> parent = parents.get(parentKey(row, warehouse));
            if (parent == null) {
                if (request.getMonths() != null && !request.getMonths().isEmpty()) {
                    throw invalid(row, "thiếu master/đầu kỳ; cần rebuild toàn kỳ trước khi chạy theo tháng");
                }
                Map<String, Object> hint = original.get(key);
                if (clean && warehouse && warehouseIdentity.containsKey(parentKey(row, true))) {
                    hint = new LinkedHashMap<>(hint == null ? Map.of() : hint);
                    hint.put("item_warehouse_id", warehouseIdentity.get(parentKey(row, true)).get("id"));
                }
                parent = parent(companyId, requester, row, hint, warehouse);
                parents.put(parentKey(row, warehouse), parent);
                newParents.add(parent);
                if (warehouse) {
                    restoredWarehouses.add(id(parent.get("id")));
                } else {
                    restoredLots.put(id(parent.get("id")), parent);
                    balances.put(id(parent.get("id")), new LotBalance(row, clean ? null : hint));
                }
            }
            validateIdentity(parent, row);
            Long parentId = id(parent.get("id"));
            if (!warehouse && Boolean.TRUE.equals(parent.get("restored_from_documents"))
                    && !balances.containsKey(parentId)) {
                if (request.getMonths() != null && !request.getMonths().isEmpty()) {
                    throw invalid(row, "master chỉ còn trong workspace; cần rebuild toàn kỳ để xác định đầu kỳ");
                }
                restoredLots.put(parentId, parent);
                balances.put(parentId, new LotBalance(parent));
            }
            if (!warehouse && balances.containsKey(parentId) && !existing.containsKey(key)) {
                balances.get(id(parent.get("id"))).apply(row, !clean);
            }
            if (resolver != null) {
                resolver.apply(row, parent);
                links.computeIfAbsent(key, ignored -> new ArrayList<>()).addAll(InventoryLotRebuildLinks.from(row));
            }
            if (!existing.containsKey(key)) {
                Map<String, Object> candidate = candidates.get(key);
                if (candidate == null) {
                    candidate = history(companyId, requester, row, parent, original.get(key), warehouse);
                    candidates.put(key, candidate);
                } else {
                    BigDecimal quantity = number(candidate.get("quantity")).add(number(row.get("quantity")));
                    if (!warehouse) {
                        BigDecimal amount = number(candidate.get("total_amount"))
                                .add(number(row.get("quantity")).multiply(number(row.get("unit_cost"))));
                        candidate.put("total_amount", amount);
                        candidate.put("unit_cost", quantity.signum() == 0 ? row.get("unit_cost")
                                : amount.divide(quantity, MONEY));
                    }
                    candidate.put("quantity", quantity);
                }
            }
        }
        assertOwnedIds(companyId, masterTable, newParents);
        if (clean && !warehouse) {
            candidates.forEach((key, candidate) -> candidate.put("old_data",
                    InventoryLotRebuildLinks.encode(links.getOrDefault(key, List.of()))));
        }
        assertOwnedIds(companyId, historyTable, new ArrayList<>(candidates.values()));
        writer.accept(masterTable, newParents);
        writer.accept(historyTable, new ArrayList<>(candidates.values()));
        // Chốt số dư từng page trong workspace để page sau nạp lại lô dùng chung;
        // không giữ toàn bộ master/lịch sử của công ty trong bộ nhớ.
        finishLots();
        return new long[]{newParents.size(), candidates.size()};
    }

    private Map<HistoryKey, Map<String, Object>> historyIndex(List<Map<String, Object>> rows, boolean warehouse) {
        return historyIndex(rows, warehouse, true);
    }

    private Map<HistoryKey, Map<String, Object>> historyIndex(List<Map<String, Object>> rows,
                                                           boolean warehouse, boolean strict) {
        Map<HistoryKey, Map<String, Object>> result = new HashMap<>();
        Set<HistoryKey> ambiguous = new HashSet<>();
        for (Map<String, Object> row : rows) {
            HistoryKey key = historyKey(row, warehouse);
            if (ambiguous.contains(key)) {
                continue;
            }
            Map<String, Object> previous = result.putIfAbsent(key, row);
            if (previous != null && !Objects.equals(previous.get("id"), row.get("id"))) {
                if (!strict) {
                    result.remove(key);
                    ambiguous.add(key);
                    continue;
                }
                throw invalid(row, "nhiều history cùng một movement; cần đối soát thay vì chọn ID tùy ý");
            }
        }
        return result;
    }

    private void assertOwnedIds(Long companyId, String table, List<Map<String, Object>> rows) {
        if (rows.isEmpty()) {
            return;
        }
        List<Long> ids = rows.stream().map(row -> id(row.get("id"))).toList();
        List<Map<String, Object>> conflicts = jdbc.queryForList("SELECT id FROM scm_inv_service." + table
                + " WHERE id IN (:ids) AND company_id<>:companyId", Map.of("companyId", companyId, "ids", ids));
        if (!conflicts.isEmpty()) {
            throw new IllegalStateException("Cannot restore " + table + ": ID belongs to another company");
        }
    }

    private void normalize(Map<String, Object> row) {
        BigDecimal factor = number(row.get("unit_factor"));
        if (factor.signum() <= 0 || row.get("base_unit") == null || row.get("item_code") == null
                || row.get("item_id") == null || row.get("site_id") == null || row.get("warehouse_id") == null) {
            throw invalid(row, "thiếu hàng hóa, chiều kho hoặc quy đổi về đơn vị gốc");
        }
        if (row.get("unit_cost") == null || number(row.get("unit_cost")).signum() < 0) {
            throw invalid(row, "thiếu hoặc âm giá vốn lịch sử");
        }
        BigDecimal quantity = number(row.get("quantity"));
        if (quantity.signum() < 0) {
            throw invalid(row, "số lượng movement âm");
        }
        row.put("quantity", quantity.multiply(factor, MONEY));
        row.put("unit_cost", number(row.get("unit_cost")).divide(factor, MONEY));
        row.put("unit", row.get("base_unit"));
    }

    private Map<String, Object> parent(Long companyId, String requester, Map<String, Object> row,
                                       Map<String, Object> hint, boolean warehouse) {
        Map<String, Object> parent = base(companyId, requester, row);
        parent.put("id", warehouse && hint != null && hint.get("item_warehouse_id") != null
                ? hint.get("item_warehouse_id") : warehouse ? SnowflakeId.getInstance().nextId() : row.get("lot_id"));
        parent.put("item_id", row.get("item_id"));
        parent.put("site_id", row.get("site_id"));
        parent.put("warehouse_id", row.get("warehouse_id"));
        parent.put("location_id", row.get("location_id"));
        parent.put("location_type", row.get("location_type"));
        parent.put("unit", row.get("unit"));
        parent.put("available", BigDecimal.ZERO);
        if (warehouse) {
            parent.put("on_hand", BigDecimal.ZERO);
            parent.put("allocated", BigDecimal.ZERO);
            parent.put("allocated_so", BigDecimal.ZERO);
            parent.put("allocated_gi", BigDecimal.ZERO);
            parent.put("allocated_transfer", BigDecimal.ZERO);
            parent.put("quantity_po", BigDecimal.ZERO);
            parent.put("quantity_pp", BigDecimal.ZERO);
        } else {
            String code = Objects.toString(row.get("lot_code"), "");
            if (code.isBlank()) {
                if (row.get("lot_catalog_id") != null) {
                    throw invalid(row, "lot_master: thiếu mã danh mục lô thủ công; cần phục hồi danh mục gốc");
                }
                String itemCode = Objects.toString(row.get("item_code"), "");
                if (itemCode.isBlank()) {
                    throw invalid(row, "lot_master: thiếu mã hàng hóa để sinh mã lô AUTO");
                }
                String prefix = "LOT_" + itemCode + "_" + LOT_DATE.format(timestamp(row.get("trans_date")).toInstant())
                        + "_";
                // Dùng chung bộ đếm theo tiền tố, không theo itemId: mã hàng chỉ khác hoa/thường vẫn không trùng.
                // MAX đã nạp từ cả ba nguồn; tăng tiếp trong RAM cho mọi lô/trang của request, không query từng lô.
                long sequence = codeSequences.merge(prefix.toUpperCase(Locale.ROOT), 1L, Long::sum);
                if (sequence > 99_999_999L) {
                    throw invalid(row, "lot_master: số tự tăng của mã LOT vượt 8 chữ số");
                }
                code = prefix + String.format(Locale.ROOT, "%08d", sequence);
            }
            if (code.length() > 255) {
                throw invalid(row, "lot_master: mã lô phục hồi vượt độ dài cho phép");
            }
            parent.put("code", code);
            parent.put("inv_header_id", row.get("inv_header_id"));
            parent.put("inv_transaction_id", row.get("inv_transaction_id"));
            parent.put("lot_catalog_id", row.get("lot_catalog_id"));
            parent.put("lot_binding_id", row.get("lot_binding_id"));
            parent.put("trans_code", row.get("trans_code"));
            parent.put("trans_type", row.get("header_trans_type"));
            parent.put("type", row.get("lot_catalog_id") == null ? "AUTO" : "MANUAL");
            parent.put("index", 0L);
            parent.put("receiver_date", row.get("receiver_date") == null
                    ? row.get("trans_date") : row.get("receiver_date"));
            parent.put("manufactured_at", row.get("manufactured_at"));
            parent.put("expired_date", row.get("expired_date"));
            parent.put("quantity", BigDecimal.ZERO);
            parent.put("unit_cost", row.get("unit_cost"));
            parent.put("total_amount", BigDecimal.ZERO);
        }
        return parent;
    }

    private Map<String, Object> history(Long companyId, String requester, Map<String, Object> row,
                                        Map<String, Object> parent, Map<String, Object> hint, boolean warehouse) {
        Map<String, Object> history = base(companyId, requester, row);
        history.put("id", hint == null ? SnowflakeId.getInstance().nextId() : hint.get("id"));
        history.put(warehouse ? "item_warehouse_id" : "lot_id", parent.get("id"));
        for (String column : List.of("item_id", "site_id", "warehouse_id", "location_id", "location_type",
                "unit", "inv_header_id", "inv_transaction_id", "trans_date", "command", "quantity")) {
            history.put(column, row.get(column));
        }
        history.put("action", row.get("header_transaction"));
        history.put("type", row.get("header_trans_type"));
        history.put("available", BigDecimal.ZERO);
        if (warehouse) {
            history.put("lot_transaction_id", receipt(row) ? null : row.get("lot_transaction_id"));
            history.put("on_hand", BigDecimal.ZERO);
            history.put("allocated", BigDecimal.ZERO);
            history.put("allocated_so", BigDecimal.ZERO);
            history.put("allocated_gi", BigDecimal.ZERO);
            if (hint != null && !clean) {
                for (String column : List.of("allocated", "allocated_so", "allocated_gi")) {
                    history.put(column, number(hint.get(column)));
                }
            }
            history.put("cancelled", MigrationConstants.ReferenceType.DOCUMENT_CANCEL
                    .equals(row.get("header_ref_type")));
        } else {
            history.put("parent_id", parent.get("id"));
            history.put("parent_type", LotMasterDTO.class.getSimpleName());
            history.put("trans_code", row.get("trans_code"));
            history.put("trans_type", row.get("header_trans_type"));
            history.put("unit_cost", row.get("unit_cost"));
            history.put("total_amount", number(row.get("quantity")).multiply(number(row.get("unit_cost"))));
        }
        return history;
    }

    private Map<String, Object> base(Long companyId, String requester, Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("company_id", companyId);
        result.put("status", 1);
        result.put("version", 0L);
        result.put("create_by", Objects.toString(row.get("header_create_by"), requester));
        result.put("create_date", row.get("trans_date"));
        result.put("update_by", requester);
        result.put("modified_date", Timestamp.from(Instant.now()));
        return result;
    }

    /** Giai đoạn 2: query danh mục cũ, giữ để đối chiếu.
private void loadCodeSequences(Long companyId, Set<Long> items) {
        Set<Long> missing = new HashSet<>(items);
        missing.removeAll(codeSequenceItems);
        if (missing.isEmpty()) {
            return;
        }
        // Catalog đã giữ mã MANUAL dù master bị mất/chưa được dựng; AUTO không được chiếm lại mã đó.
        // Nạp theo tập trước vòng movement để tránh trùng mã với hàng khác trong cùng company.
        List<Map<String, Object>> codes = jdbc.queryForList("""
                WITH prefixes AS (
                  SELECT DISTINCT UPPER('LOT_'||code||'_') prefix FROM scm_inv_service.item
                  WHERE company_id=:companyId AND id IN (:itemIds)
                ), existing_codes AS (
                  SELECT code FROM scm_inv_service.lot_master WHERE company_id=:companyId
                  UNION SELECT code FROM scm_inv_service.migrate_lot_master WHERE company_id=:companyId
                  UNION SELECT code FROM scm_inv_service.lot_catalog WHERE company_id=:companyId
                ), sequences AS (
                  SELECT UPPER(parts[1]) prefix,MAX(parts[2]::bigint) max_sequence
                  FROM existing_codes
                  CROSS JOIN LATERAL regexp_match(code,'^(.*_[0-9]{8}_)([0-9]{1,8})$') parts
                  GROUP BY UPPER(parts[1])
                )
                SELECT s.prefix,s.max_sequence
                FROM prefixes p JOIN sequences s ON LEFT(s.prefix,LENGTH(p.prefix))=p.prefix
                  AND SUBSTRING(s.prefix FROM LENGTH(p.prefix)+1) ~ '^[0-9]{8}_$'
                """, Map.of("companyId", companyId, "itemIds", missing));
        for (Map<String, Object> row : codes) {
            String prefix = row.get("prefix").toString().toUpperCase(Locale.ROOT);
            if (row.get("max_sequence") instanceof Number maximum) {
                codeSequences.merge(prefix, maximum.longValue(), Math::max);
            }
        }
        codeSequenceItems.addAll(missing);
    }
    */
    private void loadCodeSequences(Long companyId, Set<Long> items) {
        Set<Long> missing = new HashSet<>(items);
        missing.removeAll(codeSequenceItems);
        if (missing.isEmpty()) {
            return;
        }
        // Catalog đã giữ mã MANUAL dù master bị mất/chưa được dựng; AUTO không được chiếm lại mã đó.
        // Nạp theo tập trước vòng movement để tránh trùng mã với hàng khác trong cùng company.
        List<Map<String, Object>> codes = jdbc.queryForList(InventoryUnitConversionSql.withCatalog("""
                WITH prefixes AS (
                  SELECT DISTINCT UPPER('LOT_'||code||'_') prefix FROM md_items
                  WHERE company_id=:companyId AND id IN (:itemIds)
                ), existing_codes AS (
                  SELECT code FROM scm_inv_service.lot_master WHERE company_id=:companyId
                  UNION SELECT code FROM scm_inv_service.migrate_lot_master WHERE company_id=:companyId
                  UNION SELECT code FROM scm_inv_service.lot_catalog WHERE company_id=:companyId
                ), sequences AS (
                  SELECT UPPER(parts[1]) prefix,MAX(parts[2]::bigint) max_sequence
                  FROM existing_codes
                  CROSS JOIN LATERAL regexp_match(code,'^(.*_[0-9]{8}_)([0-9]{1,8})$') parts
                  GROUP BY UPPER(parts[1])
                )
                SELECT s.prefix,s.max_sequence
                FROM prefixes p JOIN sequences s ON LEFT(s.prefix,LENGTH(p.prefix))=p.prefix
                  AND SUBSTRING(s.prefix FROM LENGTH(p.prefix)+1) ~ '^[0-9]{8}_$'
                """), Map.of("companyId", companyId, "itemIds", missing, "mdItems", catalog));
        for (Map<String, Object> row : codes) {
            String prefix = row.get("prefix").toString().toUpperCase(Locale.ROOT);
            if (row.get("max_sequence") instanceof Number maximum) {
                codeSequences.merge(prefix, maximum.longValue(), Math::max);
            }
        }
        codeSequenceItems.addAll(missing);
    }

    private void finishLots() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<Long, Map<String, Object>> entry : restoredLots.entrySet()) {
            LotBalance balance = balances.get(entry.getKey());
            Map<String, Object> row = entry.getValue();
            row.put("quantity", balance.receipts);
            row.put("available", balance.quantity);
            row.put("total_amount", balance.value);
            row.put("unit_cost", balance.quantity.signum() == 0 ? balance.lastCost
                    : balance.value.divide(balance.quantity, MONEY));
            row.put("status", balance.quantity.signum() == 0 ? 0 : 1);
            rows.add(row);
        }
        if (!rows.isEmpty()) {
            for (int offset = 0; offset < rows.size(); offset += 500) {
                SqlParameterSource[] batch = rows.subList(offset, Math.min(offset + 500, rows.size())).stream()
                        .map(MapSqlParameterSource::new).toArray(SqlParameterSource[]::new);
                jdbc.batchUpdate("""
                        UPDATE scm_inv_service.migrate_lot_master
                        SET quantity=:quantity,available=:available,total_amount=:total_amount,
                            unit_cost=:unit_cost,status=:status
                        WHERE company_id=:company_id AND id=:id
                        """, batch);
            }
        }
        restoredLots.clear();
        balances.clear();
    }

    void finishWarehouses(Long companyId, String requester) {
        if (restoredWarehouses.isEmpty()) {
            return;
        }
        // Allocation còn HOLD là nguồn hiện tại; không dùng số giữ chỗ hôm nay để viết đè history quá khứ.
        Map<String, Object> params = Map.of("companyId", companyId, "requester", requester,
                "ids", restoredWarehouses);
        jdbc.update("""
                WITH held AS (
                  SELECT w.id,COALESCE(SUM(a.remaining_quantity),0) allocated,
                         COALESCE(SUM(a.remaining_quantity) FILTER (WHERE a.type IN ('GI','REQ_GI')),0) allocated_gi,
                         COALESCE(SUM(a.remaining_quantity)
                           FILTER (WHERE a.type IN ('TRANSFER','REQ_TRANSFER')),0) allocated_transfer,
                         COALESCE(SUM(a.remaining_quantity) FILTER (WHERE a.type='SO'),0) allocated_so
                  FROM scm_inv_service.migrate_item_warehouse w
                  LEFT JOIN scm_inv_service.item_warehouse_allocation a
                    ON a.company_id=w.company_id AND a.item_id=w.item_id AND a.site_id=w.site_id
                    AND a.warehouse_id=w.warehouse_id AND a.location_id IS NOT DISTINCT FROM w.location_id
                    AND a.status=1 AND a.state='HOLD'
                  WHERE w.company_id=:companyId AND w.id IN (:ids) GROUP BY w.id)
                UPDATE scm_inv_service.migrate_item_warehouse w
                SET allocated=h.allocated,allocated_so=h.allocated_so,allocated_gi=h.allocated_gi,
                    allocated_transfer=h.allocated_transfer,available=w.on_hand-h.allocated,
                    update_by=:requester,modified_date=NOW()
                FROM held h WHERE w.company_id=:companyId AND w.id=h.id
                """, params);
        List<Map<String, Object>> invalid = jdbc.queryForList("""
                SELECT item_id,site_id,warehouse_id,location_id,on_hand,allocated
                FROM scm_inv_service.migrate_item_warehouse
                WHERE company_id=:companyId AND id IN (:ids) AND (allocated<0 OR available<0)
                ORDER BY id LIMIT 20
                """, params);
        if (!invalid.isEmpty()) {
            throw new IllegalStateException("Không thể dựng tồn kho: lượng giữ chỗ không khớp tồn từ chứng từ. "
                    + invalid);
        }
    }

    private static Object parentKey(Map<String, Object> row, boolean warehouse) {
        return warehouse ? new WarehouseKey(id(row.get("item_id")), id(row.get("site_id")),
                id(row.get("warehouse_id")), id(row.get("location_id")),
                Objects.toString(row.get("unit"), "").toUpperCase(Locale.ROOT))
                : row.get("lot_id") != null ? id(row.get("lot_id")) : id(row.get("id"));
    }

    private static HistoryKey historyKey(Map<String, Object> row, boolean warehouse) {
        return new HistoryKey(id(row.get("inv_header_id")), id(row.get("inv_transaction_id")),
                warehouse ? receipt(row) ? null : id(row.get("lot_transaction_id")) : id(row.get("lot_id")),
                id(row.get("item_id")), id(row.get("site_id")), id(row.get("warehouse_id")),
                id(row.get("location_id")), Objects.toString(row.get("command"), ""));
    }

    private static boolean receipt(Map<String, Object> row) {
        String transaction = Objects.toString(row.getOrDefault("header_transaction", row.get("action")), "");
        return transaction.startsWith(MigrationConstants.TransactionType.GR)
                || List.of("INV-GR", "SR").contains(transaction);
    }

    private static void validateIdentity(Map<String, Object> parent, Map<String, Object> row) {
        for (String dimension : List.of("item_id", "site_id", "warehouse_id", "location_id")) {
            if (!Objects.equals(id(parent.get(dimension)), id(row.get(dimension)))) {
                throw invalid(row, "lot_master: lotId hoặc bucket có chiều hàng/kho không khớp: " + dimension);
            }
        }
    }

    private static String direction(Map<String, Object> row) {
        String transaction = Objects.toString(row.get("header_transaction"), "").toUpperCase(Locale.ROOT);
        String type = Objects.toString(row.get("header_trans_type"), "").toUpperCase(Locale.ROOT);
        String result;
        if (transaction.startsWith("TRANSFER")) {
            String side = Objects.toString(row.get("lot_ref_type"), "");
            return "source".equalsIgnoreCase(side) ? DECREASE : "target".equalsIgnoreCase(side) ? INCREASE : null;
        } else if (transaction.startsWith("ADJ-IN") || "ADJ-IN".equals(type)) {
            result = INCREASE;
        } else if (transaction.startsWith("ADJ-OUT") || "ADJ-OUT".equals(type)
                || transaction.startsWith("GI") || List.of("INV-GI", "SI", "GI-RET").contains(type)
                || List.of("INV-GI", "SI").contains(transaction)) {
            result = DECREASE;
        } else if (transaction.startsWith("GR") || List.of("INV-GR", "SR").contains(transaction)
                || List.of("INV-GR", "SR").contains(type)) {
            result = INCREASE;
        } else {
            return null;
        }
        return MigrationConstants.ReferenceType.DOCUMENT_CANCEL.equals(row.get("header_ref_type"))
                ? INCREASE.equals(result) ? DECREASE : INCREASE : result;
    }

    private static IllegalStateException invalid(Map<String, Object> row, String message) {
        if (Boolean.TRUE.equals(row.get("inventory_rebuild_clean"))) {
            Map<String, Object> measured = new LinkedHashMap<>();
            measured.put("cause", message);
            measured.put("table", message.startsWith("lot_master:") ? "lot_master"
                    : row.get("lot_transaction_id") == null ? "inv_transaction" : "lot_transaction");
            measured.put("unit_cost", row.get("unit_cost"));
            measured.put("unit_factor", row.get("unit_factor"));
            return InventoryRebuildProblems.failure(row, "inventory_migrate_movement_invalid", measured);
        }
        return new IllegalStateException("Không thể dựng tồn từ chứng từ " + row.get("header_code")
                + ", hàng " + row.get("item_code") + ", transaction=" + row.get("inv_transaction_id")
                + ", lotId=" + row.get("lot_id") + ": " + message);
    }

    private static Long id(Object value) {
        return value == null ? null : value instanceof Number number ? number.longValue()
                : Long.valueOf(value.toString());
    }

    private static BigDecimal number(Object value) {
        return value == null ? BigDecimal.ZERO : value instanceof BigDecimal decimal ? decimal
                : new BigDecimal(value.toString());
    }

    private static Timestamp timestamp(Object value) {
        if (value instanceof Timestamp time) {
            return time;
        }
        if (value instanceof Instant instant) {
            return Timestamp.from(instant);
        }
        throw new IllegalStateException("Thiếu ngày giao dịch để phân trang chứng từ dựng tồn");
    }

    private record WarehouseKey(Long item, Long site, Long warehouse, Long location, String unit) {
    }

    private record HistoryKey(Long header, Long transaction, Long lot, Long item, Long site,
                              Long warehouse, Long location, String command) {
    }

    private static final class LotBalance {
        private BigDecimal quantity = BigDecimal.ZERO;
        private BigDecimal value = BigDecimal.ZERO;
        private BigDecimal receipts = BigDecimal.ZERO;
        private BigDecimal lastCost = BigDecimal.ZERO;

        private LotBalance(Map<String, Object> parent) {
            quantity = number(parent.get("available"));
            receipts = number(parent.get("quantity"));
            value = number(parent.get("total_amount"));
            // Giá lưu 6 số lẻ có thể đã làm tròn; value là số chuyển tiếp giữa các page.
            lastCost = quantity.signum() == 0 ? number(parent.get("unit_cost")) : value.divide(quantity, MONEY);
        }

        private LotBalance(Map<String, Object> row, Map<String, Object> hint) {
            if (hint == null) {
                return;
            }
            if (!Objects.toString(hint.get("unit"), "").equalsIgnoreCase(row.get("unit").toString())) {
                throw invalid(row, "đơn vị history đầu kỳ không trùng đơn vị gốc; cần đối soát đầu kỳ");
            }
            BigDecimal delta = number(hint.get("quantity"));
            quantity = number(hint.get("available")).subtract(INCREASE.equals(hint.get("command"))
                    ? delta : delta.negate());
            if (quantity.signum() < 0) {
                throw invalid(row, "history gốc có số dư đầu kỳ âm");
            }
            receipts = quantity;
            lastCost = number(hint.get("unit_cost"));
            value = quantity.multiply(lastCost);
        }

        private void apply(Map<String, Object> row, boolean failImmediately) {
            BigDecimal movement = number(row.get("quantity"));
            BigDecimal cost = number(row.get("unit_cost"));
            boolean increase = INCREASE.equals(row.get("command"));
            BigDecimal previousQuantity = quantity;
            quantity = increase ? quantity.add(movement) : quantity.subtract(movement);
            if (quantity.signum() < 0) {
                if (failImmediately) {
                    throw InventoryRebuildProblems.failure(row, "inventory_migrate_negative_lot",
                            Map.of("balance_before", previousQuantity, "balance_after", quantity,
                                    "required_quantity", movement));
                }
                // Preview clean cần đi tiếp để liệt kê đủ các điểm âm. Gate SQL bắt buộc chặn/rollback
                // trước khi workspace được commit; không dùng giá trị preview này để merge.
                lastCost = lastCost.signum() == 0 ? cost : lastCost;
                value = quantity.multiply(lastCost);
                return;
            }
            String type = Objects.toString(row.get("header_trans_type"), "");
            boolean cancelled = MigrationConstants.ReferenceType.DOCUMENT_CANCEL.equals(row.get("header_ref_type"));
            if (increase) {
                if (type.startsWith("ADJ-IN") || "ADJ-IN".equals(row.get("header_transaction"))) {
                    lastCost = cost;
                } else if (quantity.signum() > 0) {
                    lastCost = previousQuantity.multiply(lastCost).add(movement.multiply(cost)).divide(quantity, MONEY);
                }
            } else if (cancelled && quantity.signum() > 0) {
                BigDecimal remainingValue = previousQuantity.multiply(lastCost).subtract(movement.multiply(cost));
                if (remainingValue.signum() < 0) {
                    throw invalid(row, "lot_master: giá trị tồn lô sau hủy nhập âm; cần đối soát giá vốn lịch sử");
                }
                lastCost = remainingValue.divide(quantity, MONEY);
            }
            value = quantity.multiply(lastCost);
            if (increase && !cancelled
                    && (receipt(row)
                        || "target".equalsIgnoreCase(Objects.toString(row.get("lot_ref_type"), "")))) {
                receipts = receipts.add(movement);
            }
        }
    }
}
