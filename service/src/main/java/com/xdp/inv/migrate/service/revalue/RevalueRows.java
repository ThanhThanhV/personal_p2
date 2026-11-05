package com.xdp.inv.migrate.service.revalue;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.xdp.inv.migrate.service.inventory.InventoryWorkspaceValidationException;
import com.xdp.lib.utils.MessageContext;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Snapshot theo tập: calculator chỉ đọc map và lập patch, không có JDBC/API trong vòng movement. */
final class RevalueRows {

    static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
            .enable(DeserializationFeature.USE_LONG_FOR_INTS);
    static final BigDecimal ZERO = BigDecimal.ZERO;

    record Key(String table, long id) { }

    record Change(String table, long id, long version, ObjectNode before, ObjectNode fields) { }

    private final Map<String, Map<Long, ObjectNode>> tables = new LinkedHashMap<>();
    private final Map<Key, Change> changes = new LinkedHashMap<>();
    private final Map<Key, ObjectNode> sourceBeforeViews = new LinkedHashMap<>();

    void add(String table, ObjectNode row) {
        tables.computeIfAbsent(table, ignored -> new LinkedHashMap<>()).put(id(row), row);
    }

    void insert(String table, ObjectNode row) {
        if (find(table, id(row)) != null) {
            throw error("ROW_ID_CONFLICT", table, row, "Định danh checkpoint mới bị trùng; chưa ghi dữ liệu.");
        }
        changes.put(new Key(table, id(row)), new Change(table, id(row), 0, JSON.createObjectNode(), row.deepCopy()));
        add(table, row);
    }

    void json(String table, ObjectNode row, String field, ObjectNode value) {
        if (!object(row.get(field)).equals((left, right) -> left.isNumber() && right.isNumber()
                ? left.decimalValue().compareTo(right.decimalValue()) : left.equals(right) ? 0 : 1, value)) {
            // jsonb_populate_record chuyển object sang TEXT cho HashMapConverter, giữ object khi cột là JSONB.
            // So sánh JSON đã parse trước để khác khoảng trắng/thứ tự key không tạo audit/version giả.
            patch(table, row, field, value);
        }
    }

    List<ObjectNode> all(String table) {
        return new ArrayList<>(tables.getOrDefault(table, Map.of()).values());
    }

    ObjectNode get(String table, long id) {
        ObjectNode row = find(table, id);
        if (row == null) {
            throw error("SOURCE_MISSING", table, null, "Không tìm thấy bản ghi " + id
                    + ". Cần phục hồi/đối soát nguồn trước khi tính lại giá.");
        }
        return row;
    }

    ObjectNode find(String table, long id) {
        return tables.getOrDefault(table, Map.of()).get(id);
    }

    void money(String table, ObjectNode row, String field, BigDecimal value) {
        BigDecimal rounded = money(value);
        BigDecimal old = decimal(row, field);
        if (old == null || old.compareTo(rounded) != 0) {
            patch(table, row, field, JSON.valueToTree(rounded));
        }
    }

    void patch(String table, ObjectNode row, String field, JsonNode value) {
        if (value.equals(row.path(field))) {
            return;
        }
        Key key = new Key(table, id(row));
        Change change = changes.computeIfAbsent(key, ignored -> {
            ObjectNode original = sourceBeforeViews.remove(key);
            return new Change(table, id(row), number(row, "version"),
                    original == null ? row.deepCopy() : original, JSON.createObjectNode());
        });
        change.fields().set(field, value.deepCopy());
        row.set(field, value.deepCopy());
    }

    /** Giá trị nhìn thấy trong calculator; audit/writer vẫn giữ full before-image thật từ DB. */
    void sourceView(String table, ObjectNode row, String field, JsonNode value) {
        if (value.equals(row.path(field))) {
            return;
        }
        Key key = new Key(table, id(row));
        if (!changes.containsKey(key)) {
            sourceBeforeViews.computeIfAbsent(key, ignored -> row.deepCopy());
        }
        row.set(field, value);
    }

    List<Change> changes() {
        return List.copyOf(changes.values());
    }

    static ObjectNode object(JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return JSON.createObjectNode();
        }
        if (node instanceof ObjectNode object) {
            return object.deepCopy();
        }
        try {
            JsonNode decoded = JSON.readTree(node.asText());
            if (decoded instanceof ObjectNode object) {
                return object;
            }
        } catch (JsonProcessingException failure) {
            throw error("SNAPSHOT_INVALID", "old_data", null, "Snapshot lịch sử không phải JSON hợp lệ.");
        }
        throw error("SNAPSHOT_INVALID", "old_data", null, "Snapshot phải là một đối tượng JSON.");
    }

    static long id(ObjectNode row) {
        return number(row, "id");
    }

    static long number(ObjectNode row, String field) {
        return row == null ? 0 : row.path(field).asLong(0);
    }

    static String text(ObjectNode row, String field) {
        return row == null ? "" : row.path(field).asText("");
    }

    static BigDecimal decimal(ObjectNode row, String field) {
        JsonNode value = row.get(field);
        return value == null || value.isNull() ? null : new BigDecimal(value.asText());
    }

    static BigDecimal value(ObjectNode row, String field) {
        BigDecimal result = decimal(row, field);
        return result == null ? ZERO : result;
    }

    static BigDecimal required(ObjectNode row, String field, String table) {
        BigDecimal result = decimal(row, field);
        if (result == null || result.signum() < 0) {
            throw error("VALUE_MISSING", table, row, "Thiếu hoặc âm " + field
                    + "; không được thay bằng 0 hay lấy trị tuyệt đối để tính tiếp.");
        }
        return result;
    }

    static BigDecimal money(BigDecimal value) {
        BigDecimal rounded = value.setScale(6, RoundingMode.HALF_UP);
        if (rounded.precision() - rounded.scale() > 32) {
            throw error("AMOUNT_OVERFLOW", "inventory", null, "Số tiền vượt giới hạn NUMERIC(38,6).");
        }
        return rounded;
    }

    static Instant time(ObjectNode row, String field) {
        String raw = text(row, field);
        if (raw.isBlank()) {
            throw error("DATE_MISSING", "inv_header", row, "Thiếu ngày nghiệp vụ, không thể sắp thứ tự replay.");
        }
        return OffsetDateTime.parse(raw.replace(' ', 'T')).toInstant();
    }

    static InventoryWorkspaceValidationException error(String rule, String table, ObjectNode row, String message) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("rule", rule);
        detail.put("table", table);
        detail.put("message", message);
        if (row != null) {
            for (String key : List.of("id", "code", "inv_header_id", "inv_transaction_id", "item_id", "site_id",
                    "warehouse_id", "location_id", "lot_id", "trans_date", "quantity", "available")) {
                if (row.hasNonNull(key)) {
                    detail.put(key, JSON.convertValue(row.get(key), Object.class));
                }
            }
        }
        String location = row == null ? "" : " [bảng=" + table + ", id=" + id(row)
                + (text(row, "code").isBlank() ? "" : ", phiếu=" + text(row, "code"))
                + ", item=" + number(row, "item_id") + ", kho=" + number(row, "warehouse_id")
                + ", lô=" + number(row, "lot_id") + "]";
        String rendered = MessageContext.getMessage("inventory_migrate.revalue.failure", new Object[]{message + location});
        if (rendered == null || rendered.contains("inventory_migrate.revalue.failure")) {
            rendered = message + location;
        }
        return new InventoryWorkspaceValidationException(Map.of("readyToApply", false, "totalErrors", 1,
                "issues", List.of(detail)), rendered);
    }

    static InventoryWorkspaceValidationException error(String rule, String table, ObjectNode row,
                                                       String message, Throwable cause) {
        InventoryWorkspaceValidationException failure = error(rule, table, row, message);
        failure.initCause(cause);
        return failure;
    }

    static void requireEqual(ObjectNode row, String field, BigDecimal expected, String table) {
        if (decimal(row, field) == null || value(row, field).compareTo(expected) != 0) {
            throw error("QUANTITY_INVARIANT", table, row, field + " đang=" + decimal(row, field)
                    + ", lượng replay=" + expected + ". Sửa giá không được thay lượng; cần phục hồi tồn trước.");
        }
    }

    static Map<String, Object> fields(ObjectNode row) {
        // DTO công khai dùng kiểu Java thuần, tương thích cả converter Jackson 2 và 3 của service.
        return JSON.convertValue(row, new TypeReference<Map<String, Object>>() { });
    }

}
