package com.xdp.inv.service;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;

import java.math.BigInteger;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Quy tắc HSD của dòng nhập kho, độc lập với số ngày tồn kho shelfLife.
 *
 * <p>
 * Lưu nháp: capture lấy cấu hình Item từ server, phát hiện phiên bản cũ và
 * tính ngày. Gửi duyệt: freeze giữ nguyên bản cấu hình đã kiểm tra.
 * Duyệt: validateStored kiểm tra bản đã chụp, không đọc lại Item mới nhất.
 * Lô AUTO dùng kết quả trên dòng; lô MANUAL còn phải khớp ngày catalog/master.
 * </p>
 *
 * <p>
 * Class chỉ tính/kiểm tra dữ liệu, không query hoặc ghi DB. Caller quản lý
 * transaction và khóa. Snapshot từ payload không được dùng làm nguồn cấu hình.
 * </p>
 */
public final class ReceiptExpiryPolicy {

    public static final String KEY = "expiryPolicy";
    public static final String ITEM_POLICY = "ITEM_POLICY";
    public static final String LEGACY_PRESERVED = "LEGACY_PRESERVED";
    public static final String CUTOVER_MIGRATION_ID = "ITEM_EXPIRY_CUTOVER_V1";

    private static final int SNAPSHOT_SCHEMA_VERSION = 2;
    private static final int POSTGRES_MIN_YEAR = -4712;
    private static final int POSTGRES_MAX_YEAR = 294276;

    private ReceiptExpiryPolicy() {
    }

    /**
     * Đọc snapshot đã persist. Null không đủ căn cứ để nhận diện phiếu legacy.
     */
    public static Map<?, ?> snapshot(InvTransactionDTO line) {
        Object value = line == null || line.getData() == null ? null : line.getData().get(KEY);
        return value instanceof Map<?, ?> map ? map : null;
    }

    /**
     * Chụp cấu hình server cho nháp; không cho ngầm chuyển phiên bản hoặc sửa HSD công thức.
     * Đổi Item được chụp lại. serialPolicy và các khóa data đã persist được giữ nguyên.
     */
    public static void capture(InvTransactionDTO line, InvTransactionDTO stored, ItemDTO item, Instant transDate) {
        if (item.getId() == null || item.getId() <= 0 || !Objects.equals(line.getItemId(), item.getId())) {
            throw snapshotInvalid(line);
        }
        ItemExpiryPolicyService.validateEffective(item.getExpiryManaged(), item.getExpiryCalculationMethod(),
                item.getExpiryDays(), item.getExpiryPolicyVersion(), item.getCode());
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
        if (previous != null && Objects.equals(stored.getItemId(), item.getId())
                && !legacy
                && !sameDraftPolicy(previous, item)
                && !Boolean.TRUE.equals(line.getRefreshExpiryPolicy())) {
            throw new BusinessException(ValidationCode.lot_master_expiry_policy_stale, item.getCode());
        }

        boolean managed = item.getExpiryManaged();
        String method = item.getExpiryCalculationMethod();
        Integer days = item.getExpiryDays();
        if (line.getExpiryDate() != null) {
            try {
                line.setExpiredAt(ExpiryDates.boundary(line.getExpiryDate()));
            } catch (DateTimeException | ArithmeticException exception) {
                throw invalid(line);
            }
        }
        if (managed && ExpiryCalculationMethod.isFormula(method)) {
            Instant base = ExpiryCalculationMethod.MANUFACTURE_DATE.equals(method) ? line.getManufacturedAt() : transDate;
            if (base == null) {
                throw new BusinessException(ExpiryCalculationMethod.MANUFACTURE_DATE.equals(method)
                        ? ValidationCode.lot_master_expiry_manufacture_required
                        : ValidationCode.lot_master_expiry_dates_invalid, item.getCode());
            }
            Instant calculated = calculate(line, base, days);
            // HSD cũ bằng bản đã lưu được tính lại khi đổi NSX/transDate/refresh;
            // một ngày khác do client tự sửa vẫn bị chặn.
            if (line.getExpiredAt() != null && !Objects.equals(line.getExpiredAt(), calculated)
                    && (stored == null || !Objects.equals(line.getExpiredAt(), stored.getExpiredAt()))) {
                throw invalid(line);
            }
            line.setExpiredAt(calculated);
        }
        if (managed && line.getExpiredAt() == null) {
            throw new BusinessException(ValidationCode.lot_master_expiry_required, item.getCode());
        }

        Map<String, Object> data = stored == null || stored.getData() == null
                ? new LinkedHashMap<>()
                : new LinkedHashMap<>(stored.getData());
        Map<String, Object> policy = new LinkedHashMap<>();
        policy.put("schemaVersion", SNAPSHOT_SCHEMA_VERSION);
        policy.put("kind", ITEM_POLICY);
        policy.put("itemId", item.getId());
        policy.put("policyVersion", ItemExpiryPolicyService.effectiveVersion(item.getExpiryPolicyVersion()));
        policy.put("managed", managed);
        policy.put("method", managed ? method : null);
        policy.put("days", managed ? days : null);
        policy.put("timezone", ExpiryDates.ZONE.getId());
        policy.put("transactionDate", transDate == null ? null : transDate.toString());
        policy.put("frozen", false);
        data.put(KEY, policy);
        line.setData(data);
        line.setExpiryDate(null);
    }

    /**
     * Duyệt chỉ dùng snapshot đã đóng băng. Chỉ marker do cutover tạo mới giữ
     * dữ liệu lịch sử; thiếu/hỏng snapshot luôn là lỗi và không đọc lại Item.
     */
    public static void validateStored(InvTransactionDTO line, Instant transDate) {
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
        if (!Boolean.TRUE.equals(policy.get("managed"))) {
            return;
        }
        if (line.getExpiredAt() == null) {
            throw new BusinessException(ValidationCode.lot_master_expiry_required, line.getItemCode());
        }

        Object storedMethod = policy.get("method");
        // Snapshot phải chứa mã chuẩn đã lưu; không sửa ngầm hoặc suy đoán mã lạ ở PENDING.
        if (!(storedMethod instanceof String method) || !ExpiryCalculationMethod.isSupported(method)) {
            throw snapshotInvalid(line);
        }
        if (ExpiryCalculationMethod.MANUAL.equals(method)) {
            return;
        }
        Long days = number(policy.get("days"));
        Instant base = ExpiryCalculationMethod.MANUFACTURE_DATE.equals(method) ? line.getManufacturedAt() : transDate;
        if (base == null || days == null || days <= 0 || days > Integer.MAX_VALUE
                || !Objects.equals(line.getExpiredAt(), calculate(line, base, days.intValue()))) {
            throw invalid(line);
        }
    }

    /**
     * Nhập thường chặn NSX tương lai, thứ tự ngày sai và hàng hết hạn.
     * Kiểm tra cả giờ thực hiện và transDate để phiếu backdate không né HSD.
     * Item không quản lý được thiếu ngày; ngày đã cung cấp vẫn phải hợp lệ.
     */
    public static void validateDates(InvTransactionDTO line, Instant transDate, Instant now) {
        Instant operationTime = now == null ? Instant.now() : now;
        validateSupportedDate(line, line.getManufacturedAt());
        validateSupportedDate(line, line.getExpiredAt());

        Instant manufacture = line.getManufacturedAt();
        if (manufacture != null && (ExpiryDates.date(manufacture).isAfter(ExpiryDates.date(operationTime))
                || (transDate != null && ExpiryDates.date(manufacture).isAfter(ExpiryDates.date(transDate)))
                || (line.getExpiredAt() != null && !line.getExpiredAt().isAfter(manufacture)))) {
            throw invalid(line);
        }
        if (!ExpiryDates.usable(line.getExpiredAt(), operationTime)
                || (transDate != null && !ExpiryDates.usable(line.getExpiredAt(), transDate))) {
            throw new BusinessException(ValidationCode.lot_master_expiry_expired,
                    line.getLotCode() == null ? line.getItemCode() : line.getLotCode());
        }
    }

    /**
     * Đóng băng snapshot thường sau validation; marker legacy chỉ do migration cấp,
     * không được freeze để đưa một phiếu mới vào luồng miễn công thức.
     */
    public static void freeze(InvTransactionDTO line) {
        Map<?, ?> policy = validateSnapshot(line, false);
        if (LEGACY_PRESERVED.equals(policy.get("kind"))) {
            throw snapshotInvalid(line);
        }
        Map<String, Object> frozen = new LinkedHashMap<>();
        policy.forEach((key, value) -> frozen.put(key.toString(), value));
        frozen.put("frozen", true);
        line.getData().put(KEY, frozen);
    }

    /**
     * So cả cấu hình và phiên bản; Item cũ null tương đương 1, không tự đổi cấu hình nháp.
     */
    private static boolean sameDraftPolicy(Map<?, ?> previous, ItemDTO item) {
        boolean managed = Boolean.TRUE.equals(item.getExpiryManaged());
        if (Boolean.TRUE.equals(previous.get("managed")) != managed
                || (managed && (!Objects.equals(previous.get("method"), item.getExpiryCalculationMethod())
                        || !Objects.equals(number(previous.get("days")), number(item.getExpiryDays()))))) {
            return false;
        }
        Long previousVersion = number(previous.get("policyVersion"));
        Long currentVersion = ItemExpiryPolicyService.effectiveVersion(item.getExpiryPolicyVersion());
        return Objects.equals(previousVersion, currentVersion);
    }

    private static Long number(Object value) {
        if (value instanceof Long || value instanceof Integer || value instanceof Short || value instanceof Byte) {
            return ((Number) value).longValue();
        }
        if (value instanceof BigInteger integer && integer.bitLength() < Long.SIZE) {
            return integer.longValue();
        }
        return null;
    }

    /** Kiểm tra schema 1 đã lưu và schema 2 mới; không query và không sửa snapshot. */
    private static Map<?, ?> validateSnapshot(InvTransactionDTO line, boolean requireFrozen) {
        Map<?, ?> policy = snapshot(line);
        if (policy == null) {
            if (line.getData() != null && line.getData().containsKey(KEY)) {
                throw snapshotInvalid(line);
            }
            throw new BusinessException(ValidationCode.lot_master_expiry_snapshot_missing, line.getItemCode());
        }
        Long schema = number(policy.get("schemaVersion"));
        if ((!Objects.equals(schema, 1L) && !Objects.equals(schema, 2L))
                || line.getItemId() == null || line.getItemId() <= 0
                || !Objects.equals(number(policy.get("itemId")), line.getItemId())
                || !ExpiryDates.ZONE.getId().equals(policy.get("timezone"))
                || !(policy.get("frozen") instanceof Boolean)
                || (requireFrozen && !Boolean.TRUE.equals(policy.get("frozen")))) {
            throw snapshotInvalid(line);
        }
        boolean legacy = LEGACY_PRESERVED.equals(policy.get("kind"));
        if (legacy) {
            if (!Objects.equals(schema, 2L) || !Boolean.TRUE.equals(policy.get("frozen"))
                    || !CUTOVER_MIGRATION_ID.equals(policy.get("migrationId"))
                    || policy.containsKey("managed") || policy.containsKey("method")
                    || policy.containsKey("days") || policy.containsKey("policyVersion")) {
                throw snapshotInvalid(line);
            }
            return policy;
        }
        if ((Objects.equals(schema, 2L) && (!ITEM_POLICY.equals(policy.get("kind"))
                        || !policy.containsKey("transactionDate")))
                || (Objects.equals(schema, 1L) && policy.containsKey("kind"))) {
            throw snapshotInvalid(line);
        }
        Long version = number(policy.get("policyVersion"));
        Long days = number(policy.get("days"));
        if (!(policy.get("managed") instanceof Boolean managed) || version == null || version <= 0
                || (managed && (!(policy.get("method") instanceof String method)
                        || !ExpiryCalculationMethod.isSupported(method)
                        || (ExpiryCalculationMethod.isFormula(method)
                                ? days == null || days <= 0 || days > Integer.MAX_VALUE
                                : policy.get("days") != null)))
                || (!managed && (policy.get("method") != null || policy.get("days") != null))) {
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

    /**
     * Chặn miền ngày Java vượt TIMESTAMPTZ trước khi đi tới JDBC/PostgreSQL.
     */
    private static void validateSupportedDate(InvTransactionDTO line, Instant value) {
        if (value == null) {
            return;
        }
        try {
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
