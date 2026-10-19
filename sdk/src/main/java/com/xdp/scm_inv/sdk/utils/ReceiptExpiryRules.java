package com.xdp.scm_inv.sdk.utils;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;

import java.math.BigInteger;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Quy tắc NSX/HSD dùng chung cho GR mua hàng và nhập kho.
 * Chỉ tính/kiểm tra trong bộ nhớ; caller cung cấp Item/bản đã lưu tin cậy và quản lý transaction.
 */
public final class ReceiptExpiryRules {

    public static final String KEY = "expiryPolicy";
    public static final String ITEM_POLICY = "ITEM_POLICY";
    public static final String LEGACY_PRESERVED = "LEGACY_PRESERVED";
    public static final String CUTOVER_MIGRATION_ID = "ITEM_EXPIRY_CUTOVER_V1";
    public static final String EXPIRY_MANAGED = "expiryManaged";
    public static final String EXPIRY_CALCULATION_METHOD = "expiryCalculationMethod";
    public static final String EXPIRY_DAYS = "expiryDays";
    public static final String EXPIRY_POLICY_VERSION = "expiryPolicyVersion";

    private static final int SNAPSHOT_SCHEMA_VERSION = 3;
    private static final Map<String, String> LEGACY_FIELD_NAMES = Map.of(
            EXPIRY_MANAGED, "managed", EXPIRY_CALCULATION_METHOD, "method",
            EXPIRY_DAYS, "days", EXPIRY_POLICY_VERSION, "policyVersion");
    private static final int POSTGRES_MIN_YEAR = -4712;
    private static final int POSTGRES_MAX_YEAR = 294276;

    private ReceiptExpiryRules() {
    }

    public static long effectiveVersion(Long version) {
        // Item cũ chưa có version được đọc như phiên bản 1; không ghi DB tại đây.
        return version == null ? 1L : version;
    }

    public static void validateEffective(Boolean managed, String method, Integer days, Long version, String code) {
        // Chỉ version được mặc định; flag null hoặc tổ hợp method/days sai phải báo lỗi.
        boolean valid = managed != null && effectiveVersion(version) > 0;
        if (valid && managed) {
            valid = ExpiryCalculationMethod.isSupported(method)
                    && (ExpiryCalculationMethod.isFormula(method) ? days != null && days > 0 : days == null);
        } else if (valid) {
            valid = method == null && days == null;
        }
        if (!valid) {
            throw new BusinessException(ValidationCode.lot_master_expiry_policy_invalid, code);
        }
    }

    public static Map<?, ?> snapshot(InvTransactionDTO line) {
        Object value = line == null || line.getData() == null ? null : line.getData().get(KEY);
        return value instanceof Map<?, ?> map ? map : null;
    }

    public static String snapshotFieldName(Map<?, ?> policy, String itemFieldName) {
        // Schema 1/2 dùng tên cũ; chỉ đổi cách đọc, không sửa snapshot đã đóng băng.
        return Objects.equals(number(policy.get("schemaVersion")), (long) SNAPSHOT_SCHEMA_VERSION)
                ? itemFieldName : LEGACY_FIELD_NAMES.getOrDefault(itemFieldName, itemFieldName);
    }

    public static Object snapshotValue(Map<?, ?> policy, String itemFieldName) {
        return policy.get(snapshotFieldName(policy, itemFieldName));
    }

    public static void capture(InvTransactionDTO line, InvTransactionDTO stored, ItemDTO item, Instant transDate) {
        capture(line, stored, item, transDate, false);
    }

    public static void capture(InvTransactionDTO line, InvTransactionDTO stored, ItemDTO item,
                               Instant transDate, boolean allowIncomplete) {
        if (item.getId() == null || item.getId() <= 0 || !Objects.equals(line.getItemId(), item.getId())) {
            throw snapshotInvalid(line);
        }
        validateEffective(item.getExpiryManaged(), item.getExpiryCalculationMethod(),
                item.getExpiryDays(), item.getExpiryPolicyVersion(), item.getCode());
        // stored là bản DB tin cậy; snapshot trong payload không thay thế cấu hình Item server.
        Map<?, ?> previous = snapshot(stored);
        boolean legacy = false;
        if (previous != null && Objects.equals(stored.getItemId(), item.getId())) {
            if (LEGACY_PRESERVED.equals(previous.get("kind"))) {
                validateSnapshot(stored, false);
                legacy = true;
            } else if (!Boolean.TRUE.equals(line.getRefreshExpiryPolicy())) {
                validateSnapshot(stored, false);
            }
        } else if (stored != null && Objects.equals(stored.getItemId(), item.getId())
                && stored.getData() != null && stored.getData().containsKey(KEY)
                && !Boolean.TRUE.equals(line.getRefreshExpiryPolicy())) {
            throw snapshotInvalid(line);
        }
        // Nháp lệch cấu hình phải refresh rõ ràng, không tự chuyển phiên bản khi lưu/gửi duyệt.
        if (previous != null && Objects.equals(stored.getItemId(), item.getId())
                && !legacy
                && !matchesPolicy(previous, item)
                && !Boolean.TRUE.equals(line.getRefreshExpiryPolicy())) {
            throw new BusinessException(ValidationCode.lot_master_expiry_policy_stale, item.getCode());
        }

        boolean managed = item.getExpiryManaged();
        String method = item.getExpiryCalculationMethod();
        Integer days = item.getExpiryDays();
        // MANUAL giữ nguyên mốc expiredAt nhận vào; công thức được tính từ ngày gốc bên dưới.
        if (managed && ExpiryCalculationMethod.isFormula(method)) {
            Instant base = ExpiryCalculationMethod.MANUFACTURE_DATE.equals(method) ? line.getManufacturedAt() : transDate;
            if (base == null && !allowIncomplete) {
                throw new BusinessException(ExpiryCalculationMethod.MANUFACTURE_DATE.equals(method)
                        ? ValidationCode.lot_master_expiry_manufacture_required
                        : ValidationCode.lot_master_expiry_dates_invalid, item.getCode());
            }
            // Thiếu NSX chỉ được để trống ở nháp đồng bộ thủ công, không suy đoán ngày.
            Instant calculated = base == null ? null : calculate(line, base, days);
            // HSD cũ bằng bản đã lưu được tính lại khi đổi NSX/transDate/refresh;
            // một ngày khác do client tự sửa vẫn bị chặn.
            if (line.getExpiredAt() != null && !Objects.equals(line.getExpiredAt(), calculated)
                    && (stored == null || !Objects.equals(line.getExpiredAt(), stored.getExpiredAt()))) {
                throw invalid(line);
            }
            line.setExpiredAt(calculated);
        }
        if (managed && line.getExpiredAt() == null && !allowIncomplete) {
            throw new BusinessException(ValidationCode.lot_master_expiry_required, item.getCode());
        }

        // Gộp metadata đã lưu và đầu vào, chỉ thay expiryPolicy bằng cấu hình server.
        Map<String, Object> data = new LinkedHashMap<>();
        if (stored != null && stored.getData() != null) {
            data.putAll(stored.getData());
        }
        if (line.getData() != null) {
            data.putAll(line.getData());
        }
        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("schemaVersion", SNAPSHOT_SCHEMA_VERSION);
        policy.put("kind", ITEM_POLICY);
        policy.put("itemId", item.getId());
        policy.put(EXPIRY_POLICY_VERSION, effectiveVersion(item.getExpiryPolicyVersion()));
        policy.put(EXPIRY_MANAGED, managed);
        policy.put(EXPIRY_CALCULATION_METHOD, managed ? method : null);
        policy.put(EXPIRY_DAYS, managed ? days : null);
        policy.put("timezone", ExpiryDates.ZONE.getId());
        policy.put("transactionDate", transDate == null ? null : transDate.toString());
        policy.put("frozen", false);
        data.put(KEY, policy);
        line.setData(data);
    }

    public static void validateStored(InvTransactionDTO line, Instant transDate) {
        validateStored(line, transDate, false);
    }

    public static void validateStored(InvTransactionDTO line, Instant transDate, boolean allowIncomplete) {
        // Khi duyệt/sync dùng snapshot frozen, không lấy lại cấu hình Item mới nhất.
        Map<?, ?> policy = validateSnapshot(line, true);
        if (LEGACY_PRESERVED.equals(policy.get("kind"))) {
            return;
        }
        Object recordedDate = policy.get("transactionDate");
        if (recordedDate != null) {
            try {
                if (!(recordedDate instanceof String date) || !Objects.equals(Instant.parse(date), transDate)) {
                    throw snapshotInvalid(line);
                }
            } catch (DateTimeException exception) {
                throw snapshotInvalid(line);
            }
        }
        if (!Boolean.TRUE.equals(snapshotValue(policy, EXPIRY_MANAGED))) {
            return;
        }
        if (line.getExpiredAt() == null && !allowIncomplete) {
            throw new BusinessException(ValidationCode.lot_master_expiry_required, line.getItemCode());
        }

        Object storedMethod = snapshotValue(policy, EXPIRY_CALCULATION_METHOD);
        // Snapshot phải chứa mã chuẩn đã lưu; không sửa ngầm hoặc suy đoán mã lạ ở PENDING.
        if (!(storedMethod instanceof String method) || !ExpiryCalculationMethod.isSupported(method)) {
            throw snapshotInvalid(line);
        }
        if (ExpiryCalculationMethod.MANUAL.equals(method)) {
            return;
        }
        Long days = number(snapshotValue(policy, EXPIRY_DAYS));
        Instant base = ExpiryCalculationMethod.MANUFACTURE_DATE.equals(method) ? line.getManufacturedAt() : transDate;
        // Sync thủ công chỉ nới thiếu ngày; đã nhập ngày thì vẫn phải đúng công thức.
        if (allowIncomplete && base == null && line.getExpiredAt() == null) {
            return;
        }
        if (base == null || days == null || days <= 0 || days > Integer.MAX_VALUE
                || !Objects.equals(line.getExpiredAt(), calculate(line, base, days.intValue()))) {
            throw invalid(line);
        }
    }

    public static void validateDates(InvTransactionDTO line, Instant transDate, Instant now) {
        Instant operationTime = now == null ? Instant.now() : now;
        validateSupportedDate(line, line.getManufacturedAt());
        validateSupportedDate(line, line.getExpiredAt());

        // NSX được so theo ngày Việt Nam, phải hợp lệ ở cả giờ thực hiện và ngày giao dịch.
        Instant manufacture = line.getManufacturedAt();
        if (manufacture != null && (ExpiryDates.date(manufacture).isAfter(ExpiryDates.date(operationTime))
                || (transDate != null && ExpiryDates.date(manufacture).isAfter(ExpiryDates.date(transDate)))
                || (line.getExpiredAt() != null && !line.getExpiredAt().isAfter(manufacture)))) {
            throw invalid(line);
        }
        // Backdate không được dùng để nhận hàng đã hết hạn tại giờ thao tác.
        if (!ExpiryDates.usable(line.getExpiredAt(), operationTime)
                || (transDate != null && !ExpiryDates.usable(line.getExpiredAt(), transDate))) {
            throw new BusinessException(ValidationCode.lot_master_expiry_expired,
                    line.getLotCode() == null ? line.getItemCode() : line.getLotCode());
        }
    }

    public static void freeze(InvTransactionDTO line) {
        // Caller kiểm tra ngày trước khi freeze; marker legacy chỉ do cutover cấp.
        Map<?, ?> policy = validateSnapshot(line, false);
        if (LEGACY_PRESERVED.equals(policy.get("kind"))) {
            throw snapshotInvalid(line);
        }
        Map<String, Object> frozen = new LinkedHashMap<>();
        policy.forEach((key, value) -> frozen.put(key.toString(), value));
        frozen.put("frozen", true);
        line.getData().put(KEY, frozen);
    }

    public static boolean matchesPolicy(Map<?, ?> previous, ItemDTO item) {
        if (previous == null || item == null || item.getExpiryManaged() == null) {
            return false;
        }
        // Đối chiếu cấu hình và phiên bản sau bước kiểm tra schema; không sửa snapshot.
        boolean managed = Boolean.TRUE.equals(item.getExpiryManaged());
        if (Boolean.TRUE.equals(snapshotValue(previous, EXPIRY_MANAGED)) != managed
                || (managed && (!Objects.equals(snapshotValue(previous, EXPIRY_CALCULATION_METHOD),
                        item.getExpiryCalculationMethod())
                        || !Objects.equals(number(snapshotValue(previous, EXPIRY_DAYS)), number(item.getExpiryDays()))))) {
            return false;
        }
        Long previousVersion = number(snapshotValue(previous, EXPIRY_POLICY_VERSION));
        Long currentVersion = effectiveVersion(item.getExpiryPolicyVersion());
        return Objects.equals(previousVersion, currentVersion);
    }

    private static Long number(Object value) {
        // Chỉ nhận số nguyên JSON, không ép chuỗi hoặc số thập phân thành version/số ngày.
        if (value instanceof Long || value instanceof Integer || value instanceof Short || value instanceof Byte) {
            return ((Number) value).longValue();
        }
        if (value instanceof BigInteger integer && integer.bitLength() < Long.SIZE) {
            return integer.longValue();
        }
        return null;
    }

    private static Map<?, ?> validateSnapshot(InvTransactionDTO line, boolean requireFrozen) {
        Map<?, ?> policy = snapshot(line);
        if (policy == null) {
            if (line.getData() != null && line.getData().containsKey(KEY)) {
                throw snapshotInvalid(line);
            }
            throw new BusinessException(ValidationCode.lot_master_expiry_snapshot_missing, line.getItemCode());
        }
        // Schema 3 thống nhất tên với Item; schema 1/2 tiếp tục đọc đúng định dạng lịch sử.
        Long schema = number(policy.get("schemaVersion"));
        boolean currentSchema = Objects.equals(schema, (long) SNAPSHOT_SCHEMA_VERSION);
        if ((!Objects.equals(schema, 1L) && !Objects.equals(schema, 2L) && !currentSchema)
                || line.getItemId() == null || line.getItemId() <= 0
                || !Objects.equals(number(policy.get("itemId")), line.getItemId())
                || !ExpiryDates.ZONE.getId().equals(policy.get("timezone"))
                || !(policy.get("frozen") instanceof Boolean)
                || (requireFrozen && !Boolean.TRUE.equals(policy.get("frozen")))) {
            throw snapshotInvalid(line);
        }
        boolean legacy = LEGACY_PRESERVED.equals(policy.get("kind"));
        // Không nhận lẫn hai tên của cùng cấu hình, kể cả alias null hoặc có giá trị giống nhau.
        for (Map.Entry<String, String> field : LEGACY_FIELD_NAMES.entrySet()) {
            if ((legacy && (policy.containsKey(field.getKey()) || policy.containsKey(field.getValue())))
                    || (!legacy && policy.containsKey(currentSchema ? field.getValue() : field.getKey()))) {
                throw snapshotInvalid(line);
            }
        }
        // Phiếu cutover chỉ được giữ ngày cũ khi có đúng marker, không mang cấu hình Item giả.
        if (legacy) {
            if (!Objects.equals(schema, 2L) || !Boolean.TRUE.equals(policy.get("frozen"))
                    || !CUTOVER_MIGRATION_ID.equals(policy.get("migrationId"))) {
                throw snapshotInvalid(line);
            }
            return policy;
        }
        if (((Objects.equals(schema, 2L) || currentSchema) && (!ITEM_POLICY.equals(policy.get("kind"))
                        || !policy.containsKey("transactionDate")))
                || (Objects.equals(schema, 1L) && policy.containsKey("kind"))) {
            throw snapshotInvalid(line);
        }
        Long version = number(snapshotValue(policy, EXPIRY_POLICY_VERSION));
        Object storedDays = snapshotValue(policy, EXPIRY_DAYS);
        Object storedMethod = snapshotValue(policy, EXPIRY_CALCULATION_METHOD);
        Long days = number(storedDays);
        if (!(snapshotValue(policy, EXPIRY_MANAGED) instanceof Boolean managed) || version == null || version <= 0
                || (managed && (!(storedMethod instanceof String method)
                        || !ExpiryCalculationMethod.isSupported(method)
                        || (ExpiryCalculationMethod.isFormula(method)
                                ? days == null || days <= 0 || days > Integer.MAX_VALUE
                                : storedDays != null)))
                || (!managed && (storedMethod != null || storedDays != null))) {
            throw snapshotInvalid(line);
        }
        Object transactionDate = policy.get("transactionDate");
        if (transactionDate != null) {
            try {
                if (!(transactionDate instanceof String date)) {
                    throw snapshotInvalid(line);
                }
                Instant.parse(date);
            } catch (DateTimeException exception) {
                throw snapshotInvalid(line);
            }
        }
        return policy;
    }

    private static BusinessException snapshotInvalid(InvTransactionDTO line) {
        return new BusinessException(ValidationCode.lot_master_expiry_snapshot_invalid, line.getItemCode());
    }

    private static void validateSupportedDate(InvTransactionDTO line, Instant value) {
        if (value == null) {
            return;
        }
        try {
            // Chặn ngày vượt miền TIMESTAMPTZ trước khi gửi xuống JDBC/PostgreSQL.
            int year = ExpiryDates.date(value).getYear();
            if (year < POSTGRES_MIN_YEAR || year > POSTGRES_MAX_YEAR) {
                throw invalid(line);
            }
        } catch (DateTimeException | ArithmeticException exception) {
            throw invalid(line);
        }
    }

    private static Instant calculate(InvTransactionDTO line, Instant base, int days) {
        try {
            // Cộng ngày theo lịch Việt Nam rồi trả mốc hết hạn loại trừ.
            Instant result = ExpiryDates.calculate(base, days);
            validateSupportedDate(line, result);
            return result;
        } catch (DateTimeException | ArithmeticException exception) {
            throw invalid(line);
        }
    }

    private static BusinessException invalid(InvTransactionDTO line) {
        return new BusinessException(ValidationCode.lot_master_expiry_dates_invalid, line.getItemCode());
    }
}
