package com.xdp.inv.service;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ExpiryCalculationMethod;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants.ValidationCode;
import com.xdp.scm_inv.sdk.utils.ExpiryDates;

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
    private static final int SNAPSHOT_SCHEMA_VERSION = 1;
    private static final long BASELINE_POLICY_VERSION = 1L;
    private static final int POSTGRES_MIN_YEAR = -4712;
    private static final int POSTGRES_MAX_YEAR = 294276;

    private ReceiptExpiryPolicy() {
    }

    /**
     * Đọc snapshot đã persist; null thể hiện dòng legacy chưa có cấu hình HSD.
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
        Map<?, ?> previous = snapshot(stored);
        if (previous != null && Objects.equals(stored.getItemId(), item.getId())
                && !sameDraftPolicy(previous, item)
                && !Boolean.TRUE.equals(line.getRefreshExpiryPolicy())) {
            throw new BusinessException(ValidationCode.lot_master_expiry_policy_stale, item.getCode());
        }

        boolean managed = Boolean.TRUE.equals(item.getExpiryManaged());
        String method = item.getExpiryCalculationMethod();
        Integer days = item.getExpiryDays();
        if (managed && (!ExpiryCalculationMethod.isSupported(method)
                || (ExpiryCalculationMethod.isFormula(method) && (days == null || days <= 0)))) {
            throw new BusinessException(ValidationCode.lot_master_expiry_policy_invalid, item.getCode());
        }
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
        policy.put("itemId", item.getId());
        // Null là phiên bản chưa biết của dữ liệu cũ; không suy đoán history ở đường đọc GR.
        policy.put("policyVersion", item.getExpiryPolicyVersion());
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
     * Duyệt theo snapshot của phiếu PENDING. Legacy thiếu snapshot giữ dữ liệu gốc;
     * không tạo một bản lịch sử giả từ cấu hình Item hiện tại.
     */
    public static void validateStored(InvTransactionDTO line, Instant transDate) {
        Map<?, ?> policy = snapshot(line);
        if (policy == null) {
            return;
        }
        if (!Objects.equals(number(policy.get("itemId")), line.getItemId())) {
            throw invalid(line);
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
            throw invalid(line);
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
     * Đánh dấu snapshot đã gửi duyệt; không thay đổi cấu hình hoặc ngày đã xác định.
     */
    public static void freeze(InvTransactionDTO line) {
        Map<?, ?> policy = snapshot(line);
        if (policy == null) {
            return;
        }
        Map<String, Object> frozen = new LinkedHashMap<>();
        policy.forEach((key, value) -> frozen.put(key.toString(), value));
        frozen.put("frozen", true);
        line.getData().put(KEY, frozen);
    }

    /**
     * Phục hồi null về baseline 1 không làm nháp stale nếu cấu hình áp dụng giữ nguyên.
     * Vẫn chặn null lên phiên bản cao hơn hoặc cấu hình đổi khi cả hai version null.
     * Item chưa bật HSD bỏ qua method/days dư; không dùng shelfLife để suy công thức.
     */
    private static boolean sameDraftPolicy(Map<?, ?> previous, ItemDTO item) {
        boolean managed = Boolean.TRUE.equals(item.getExpiryManaged());
        if (Boolean.TRUE.equals(previous.get("managed")) != managed
                || (managed && (!Objects.equals(previous.get("method"), item.getExpiryCalculationMethod())
                        || !Objects.equals(number(previous.get("days")), number(item.getExpiryDays()))))) {
            return false;
        }
        Long previousVersion = number(previous.get("policyVersion"));
        Long currentVersion = item.getExpiryPolicyVersion();
        return Objects.equals(previousVersion, currentVersion)
                || (previous.get("policyVersion") == null
                        && Objects.equals(currentVersion, BASELINE_POLICY_VERSION));
    }

    private static Long number(Object value) {
        return value instanceof Number number ? number.longValue() : null;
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
