package com.xdp.inv.service.summary;

import java.math.BigDecimal;
import java.math.MathContext;

/**
 * Bộ tính giá trị tồn kho theo phương pháp bình quân gia quyền từng kỳ (tháng).
 *
 * <p>Lớp này là hàm thuần: không đọc/ghi cơ sở dữ liệu và không làm thay đổi tham số đầu vào.
 * Toàn bộ số lượng, thành tiền và đơn giá được giữ bằng {@link BigDecimal} với
 * {@link MathContext#DECIMAL128}; việc giới hạn scale khi lưu/hiển thị nằm ngoài calculator.</p>
 *
 * <p>Có hai loại giảm:</p>
 * <ul>
 *     <li>{@code wacDecreaseQty}: xuất thông thường, được định giá theo WAC của tháng.</li>
 *     <li>{@code fixedDecreaseQty/fixedDecreaseAmount}: giảm phải giữ nguyên giá trị gốc,
 *     ví dụ GI_RET, FIFO/LOT, tách/gộp lô.</li>
 * </ul>
 */
public final class MonthlyWarehouseValuation {

    private MonthlyWarehouseValuation() {
    }

    /**
     * Tính trường hợp chỉ có xuất theo giá bình quân, không có phần giảm theo giá cố định.
     */
    public static Result calculate(
            BigDecimal openingQty,
            BigDecimal openingAmount,
            BigDecimal increaseQty,
            BigDecimal increaseAmount,
            BigDecimal decreaseQty
    ) {
        return calculate(openingQty, openingAmount, increaseQty, increaseAmount,
                decreaseQty, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    /**
     * Tính đầy đủ diễn biến giá trị của một bucket kho/vị trí trong một tháng.
     *
     * <pre>
     * lượng có thể xuất = tồn đầu kỳ + tăng trong kỳ
     * WAC xuất          = (giá trị đầu kỳ + giá trị tăng) / lượng có thể xuất
     * giá trị giảm      = lượng giảm WAC × WAC xuất + giá trị giảm cố định
     * tồn cuối kỳ       = lượng có thể xuất - tổng lượng giảm
     * giá trị cuối kỳ   = giá trị có thể xuất - giá trị giảm
     * </pre>
     *
     * @throws IllegalArgumentException nếu đầu vào âm, xuất vượt tồn, hoặc kết quả còn hàng
     *                                  nhưng giá trị tồn bị âm
     */
    public static Result calculate(
            BigDecimal openingQty,
            BigDecimal openingAmount,
            BigDecimal increaseQty,
            BigDecimal increaseAmount,
            BigDecimal wacDecreaseQty,
            BigDecimal fixedDecreaseQty,
            BigDecimal fixedDecreaseAmount
    ) {
        BigDecimal safeOpeningQty = nvl(openingQty);
        BigDecimal safeOpeningAmount = nvl(openingAmount);
        BigDecimal safeIncreaseQty = nvl(increaseQty);
        BigDecimal safeIncreaseAmount = nvl(increaseAmount);
        BigDecimal safeDecreaseQty = nvl(wacDecreaseQty);
        BigDecimal safeFixedDecreaseQty = nvl(fixedDecreaseQty);
        BigDecimal safeFixedDecreaseAmount = nvl(fixedDecreaseAmount);

        rejectNegative("openingQty", safeOpeningQty);
        rejectNegative("openingAmount", safeOpeningAmount);
        rejectNegative("increaseQty", safeIncreaseQty);
        rejectNegative("increaseAmount", safeIncreaseAmount);
        rejectNegative("decreaseQty", safeDecreaseQty);
        rejectNegative("fixedDecreaseQty", safeFixedDecreaseQty);
        rejectNegative("fixedDecreaseAmount", safeFixedDecreaseAmount);

        // Toàn bộ tăng trong tháng được đưa vào mẫu số trước khi định giá phần xuất AVERAGE.
        BigDecimal valuedQty = safeOpeningQty.add(safeIncreaseQty);
        BigDecimal valuedAmount = safeOpeningAmount.add(safeIncreaseAmount);
        BigDecimal totalDecreaseQty = safeDecreaseQty.add(safeFixedDecreaseQty);
        if (totalDecreaseQty.compareTo(valuedQty) > 0) {
            throw new IllegalArgumentException(
                    "Số lượng giảm trong tháng vượt tồn có thể xuất: tồn="
                            + valuedQty.toPlainString() + ", giảm=" + totalDecreaseQty.toPlainString());
        }

        BigDecimal averageCost = valuedQty.signum() == 0
                ? BigDecimal.ZERO
                : valuedAmount.divide(valuedQty, MathContext.DECIMAL128);
        BigDecimal decreaseAmount = safeDecreaseQty.multiply(averageCost).add(safeFixedDecreaseAmount);
        BigDecimal closingQty = valuedQty.subtract(totalDecreaseQty);
        BigDecimal closingAmount = valuedAmount.subtract(decreaseAmount);

        if (closingQty.signum() > 0 && closingAmount.signum() < 0) {
            throw new IllegalArgumentException("Giá trị tồn cuối tháng bị âm: giá trị="
                    + closingAmount.toPlainString() + ", số lượng=" + closingQty.toPlainString());
        }

        // Không để số dư tiền treo khi vật lý đã hết hàng.
        if (closingQty.signum() == 0) {
            closingAmount = BigDecimal.ZERO;
        }

        return new Result(averageCost, decreaseAmount, closingQty, closingAmount);
    }

    private static void rejectNegative(String name, BigDecimal value) {
        if (value.signum() < 0) {
            throw new IllegalArgumentException(name + " không được âm: " + value.toPlainString());
        }
    }

    private static BigDecimal nvl(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }

    public record Result(
            /** Giá bình quân dùng để định giá phần xuất AVERAGE trong tháng. */
            BigDecimal averageCost,
            /** Tổng giá trị giảm, gồm cả phần WAC và phần giữ giá cố định. */
            BigDecimal decreaseAmount,
            /** Số lượng tồn cuối tháng. */
            BigDecimal closingQty,
            /** Giá trị tồn cuối tháng. */
            BigDecimal closingAmount
    ) {
        /** Giá bình quân tồn cuối kỳ, được chuyển tiếp làm cơ sở đầu kỳ tháng sau. */
        public BigDecimal closingAverageCost() {
            return closingQty.signum() == 0
                    ? BigDecimal.ZERO
                    : closingAmount.divide(closingQty, MathContext.DECIMAL128);
        }
    }
}
