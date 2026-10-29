package com.xdp.inv.migrate.service.expiry;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.inv.migrate.constant.MigrationConstants.ReferenceType;
import com.xdp.inv.migrate.constant.MigrationConstants.TransactionType;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.HistoryMatch;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.ItemRow;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.Policy;
import com.xdp.inv.migrate.service.expiry.ExpiryCutoverRepository.ReceiptRow;
import com.xdp.inv.service.ItemExpiryPolicyService;
import com.xdp.inv.service.ReceiptExpiryPolicy;
import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;
import com.xdp.scm_inv.sdk.utils.ReceiptExpiryRules;

import java.time.DateTimeException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.STATUS_NEW;
import static com.xdp.scm_inv.sdk.utils.ApplicationConstants.STATUS_PENDING;

/**
 * Lập kế hoạch thuần bộ nhớ, dùng lại validator snapshot runtime để tránh lệch rule.
 * Không biến snapshot hỏng thành legacy; không đoán policy lịch sử từ Item hiện tại.
 */
final class ExpiryCutoverPlanner {

    enum Action {
        KEEP("Giữ nguyên dữ liệu hợp lệ"),
        CREATE_CURRENT_HISTORY("Bổ sung lịch sử cấu hình hiện tại còn thiếu"),
        RESTORE_ITEM("Chuẩn hóa Item theo cấu hình và lịch sử đã đối chiếu"),
        LEGACY_SNAPSHOT("Bảo toàn phiếu chờ duyệt cũ bằng marker, giữ nguyên ngày/lô"),
        RESTORE_SNAPSHOT_VERSION("Phục hồi phiên bản từ đúng một history trước cutover khớp"),
        SKIP_DRAFT_CURRENT_POLICY("Giữ nháp; lưu/gửi tiếp phải kiểm tra cấu hình Item hiện tại"),
        SKIP_OUT_OF_SCOPE("Bỏ qua phiếu đã duyệt hoặc ngoài phạm vi GR chờ duyệt/nháp"),
        REPORT_HEADER_REFERENCE("Thiếu header đúng company; giữ nguyên và đối soát riêng"),
        BLOCK_INVALID_CONFIG("Cấu hình HSD thiếu hoặc sai; cần xác nhận cấu hình đúng"),
        BLOCK_HISTORY_MISMATCH("Item và lịch sử cấu hình mới nhất không khớp"),
        BLOCK_UNKNOWN_LEGACY_CONFIG("Item thiếu cờ quản lý nhưng có cấu hình không rõ nguồn gốc"),
        BLOCK_HISTORY_ID_COLLISION("ID lịch sử migration đã được sử dụng"),
        BLOCK_MISSING_ITEM("GR chờ duyệt/nháp tham chiếu Item không tồn tại trong company"),
        BLOCK_INVALID_JSON("JSON không hợp lệ, có khóa trùng hoặc dữ liệu thừa cuối chuỗi"),
        BLOCK_INVALID_DATA_ROOT("data phải là JSON object"),
        BLOCK_INVALID_OR_AMBIGUOUS_SNAPSHOT("Snapshot sai hoặc không có đúng một history khớp phiên bản thiếu");

        final String message;

        Action(String message) {
            this.message = message;
        }

        boolean blocking() {
            return name().startsWith("BLOCK_");
        }
    }

    record ItemPlan(ItemRow row, Policy policy, Action action) {
        boolean changed() {
            return !action.blocking() && !Objects.equals(row.policy(), policy);
        }

        Map<String, Object> payload() {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("id", row.id());
            value.put("managed", policy.managed());
            value.put("method", policy.method());
            value.put("days", policy.days());
            value.put("policy_version", policy.version());
            return value;
        }
    }

    record ReceiptPlan(ReceiptRow row, Map<String, Object> policy, Action action) {
        Map<String, Object> matchPayload() {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("id", row.id());
            value.put("item_id", row.itemId());
            value.put("managed", ReceiptExpiryRules.snapshotValue(policy, ReceiptExpiryRules.EXPIRY_MANAGED));
            value.put("method", ReceiptExpiryRules.snapshotValue(policy, ReceiptExpiryRules.EXPIRY_CALCULATION_METHOD));
            value.put("days", ReceiptExpiryRules.snapshotValue(policy, ReceiptExpiryRules.EXPIRY_DAYS));
            return value;
        }

        Map<String, Object> payload() {
            Map<String, Object> value = new LinkedHashMap<>();
            value.put("id", row.id());
            value.put("item_id", row.itemId());
            value.put("header_id", row.headerId());
            value.put("original_data", row.data());
            value.put("empty_data", row.data() == null || row.data().isBlank());
            boolean restore = action == Action.RESTORE_SNAPSHOT_VERSION;
            value.put("restore_version", restore);
            // Chỉ gửi patch version, không deserialize/serialize lại các field policy mở rộng.
            value.put("policy", restore ? Map.of(
                    ReceiptExpiryRules.snapshotFieldName(policy, ReceiptExpiryRules.EXPIRY_POLICY_VERSION),
                    ReceiptExpiryRules.snapshotValue(policy, ReceiptExpiryRules.EXPIRY_POLICY_VERSION),
                    "versionMigrationId", ReceiptExpiryPolicy.CUTOVER_MIGRATION_ID) : policy);
            return value;
        }
    }

    // Mapper riêng cho dữ liệu cũ: từ chối JSON trùng khóa/thừa token, không cấu hình lại mapper API.
    private final ObjectMapper mapper = new ObjectMapper(JsonFactory.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build())
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    ItemPlan item(ItemRow row, Policy latest) {
        Policy old = row.policy();
        // Giữ kiểu boxed khi đọc legacy để history hỏng được báo BLOCK, không auto-unbox NULL.
        Boolean managed = old.managed();
        if (managed == null) {
            managed = latest == null ? Boolean.FALSE : latest.managed();
        }
        Long version = old.version();
        if (version == null) {
            version = latest == null ? Long.valueOf(1L) : latest.version();
        }
        Policy target = new Policy(managed, Boolean.FALSE.equals(old.managed()) ? null : old.method(),
                Boolean.FALSE.equals(old.managed()) ? null : old.days(),
                version);
        Action action;
        if (row.id() <= 0 || !valid(target)) {
            action = Action.BLOCK_INVALID_CONFIG;
        } else if (latest != null && (!valid(latest) || latest.version() == null || !latest.equals(target))) {
            action = Action.BLOCK_HISTORY_MISMATCH;
        } else if (latest == null && old.managed() == null && (old.method() != null || old.days() != null
                || (old.version() != null && old.version() != 1L))) {
            action = Action.BLOCK_UNKNOWN_LEGACY_CONFIG;
        } else if (latest == null) {
            action = Action.CREATE_CURRENT_HISTORY;
        } else {
            action = old.equals(target) ? Action.KEEP : Action.RESTORE_ITEM;
        }
        return new ItemPlan(row, target, action);
    }

    ReceiptPlan receipt(ReceiptRow row) {
        if (row.missingHeader()) {
            return receipt(row, Action.REPORT_HEADER_REFERENCE);
        }
        if (!TransactionType.GR.equals(row.transaction())
                || (!Objects.equals(row.status(), STATUS_PENDING) && !Objects.equals(row.status(), STATUS_NEW))
                || ReferenceType.DOCUMENT_CANCEL.equals(row.refType())) {
            return receipt(row, Action.SKIP_OUT_OF_SCOPE);
        }
        if (!row.existingItem()) {
            return receipt(row, Action.BLOCK_MISSING_ITEM);
        }
        if (Objects.equals(row.status(), STATUS_NEW)) {
            return receipt(row, Action.SKIP_DRAFT_CURRENT_POLICY);
        }
        Object data;
        try {
            data = row.data() == null || row.data().isBlank() ? Map.of() : mapper.readValue(row.data(), Object.class);
        } catch (JsonProcessingException exception) {
            return receipt(row, Action.BLOCK_INVALID_JSON);
        }
        if (!(data instanceof Map<?, ?> document)) {
            return receipt(row, Action.BLOCK_INVALID_DATA_ROOT);
        }
        Object snapshot = document.get(ReceiptExpiryPolicy.KEY);
        if (snapshot == null) {
            Map<String, Object> marker = new LinkedHashMap<>();
            marker.put("schemaVersion", 2);
            marker.put("kind", ReceiptExpiryPolicy.LEGACY_PRESERVED);
            marker.put("itemId", row.itemId());
            marker.put("frozen", true);
            marker.put("timezone", ExpiryDates.ZONE.getId());
            marker.put("migrationId", ReceiptExpiryPolicy.CUTOVER_MIGRATION_ID);
            return new ReceiptPlan(row, marker, Action.LEGACY_SNAPSHOT);
        }
        if (!(snapshot instanceof Map<?, ?> map)) {
            return receipt(row, Action.BLOCK_INVALID_OR_AMBIGUOUS_SNAPSHOT);
        }
        Map<String, Object> policy = new LinkedHashMap<>();
        map.forEach((key, value) -> policy.put(key.toString(), value));
        boolean missingVersion = !ReceiptExpiryPolicy.LEGACY_PRESERVED.equals(policy.get("kind"))
                && ReceiptExpiryRules.snapshotValue(policy, ReceiptExpiryRules.EXPIRY_POLICY_VERSION) == null;
        Map<String, Object> candidate = new LinkedHashMap<>(policy);
        if (missingVersion) {
            candidate.put(ReceiptExpiryRules.snapshotFieldName(policy, ReceiptExpiryRules.EXPIRY_POLICY_VERSION), 1L);
        }
        if (!validStored(row, candidate)) {
            return receipt(row, Action.BLOCK_INVALID_OR_AMBIGUOUS_SNAPSHOT);
        }
        return new ReceiptPlan(row, policy, missingVersion ? Action.RESTORE_SNAPSHOT_VERSION : Action.KEEP);
    }

    ReceiptPlan restore(ReceiptPlan plan, HistoryMatch match) {
        if (match == null || match.count() != 1 || match.version() == null || match.version() <= 0) {
            return receipt(plan.row(), Action.BLOCK_INVALID_OR_AMBIGUOUS_SNAPSHOT);
        }
        Map<String, Object> policy = new LinkedHashMap<>(plan.policy());
        policy.put(ReceiptExpiryRules.snapshotFieldName(policy, ReceiptExpiryRules.EXPIRY_POLICY_VERSION), match.version());
        policy.put("versionMigrationId", ReceiptExpiryPolicy.CUTOVER_MIGRATION_ID);
        return new ReceiptPlan(plan.row(), policy, Action.RESTORE_SNAPSHOT_VERSION);
    }

    String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Không thể mã hóa kế hoạch cutover HSD", exception);
        }
    }

    private boolean valid(Policy policy) {
        try {
            ItemExpiryPolicyService.validateEffective(policy.managed(), policy.method(), policy.days(), policy.version(), "");
            return true;
        } catch (BusinessException exception) {
            return false;
        }
    }

    private boolean validStored(ReceiptRow row, Map<String, Object> policy) {
        try {
            InvTransactionDTO line = InvTransactionDTO.builder().itemId(row.itemId())
                    .manufacturedAt(row.manufacturedAt()).expiredAt(row.expiredAt())
                    .data(Map.of(ReceiptExpiryPolicy.KEY, policy)).build();
            ReceiptExpiryPolicy.validateStored(line, row.transDate());
            if (Boolean.TRUE.equals(ReceiptExpiryRules.snapshotValue(policy, ReceiptExpiryRules.EXPIRY_MANAGED))
                    && row.expiredAt() != null) {
                int year = ExpiryDates.date(row.expiredAt()).getYear();
                return year >= -4712 && year <= 294276;
            }
            return true;
        } catch (BusinessException | DateTimeException | ArithmeticException exception) {
            return false;
        }
    }

    private ReceiptPlan receipt(ReceiptRow row, Action action) {
        return new ReceiptPlan(row, Map.of(), action);
    }
}
