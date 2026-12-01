package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnore;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
@Schema(description = "Kết quả kiểm tra Min/Max: WARN cho phép lưu kèm thông báo cảnh báo; BLOCK từ chối lưu khi có vi phạm")
public class StockLimitResult {
    @Schema(description = "Chế độ kiểm soát")
    public enum Mode { WARN, BLOCK }

    @Schema(description = "Loại ngưỡng kiểm tra: MIN (tồn tối thiểu) hoặc MAX (tồn tối đa)")
    public enum Limit { MIN, MAX }

    @Schema(description = "Chế độ kiểm soát áp dụng: WARN hoặc BLOCK", example = "WARN")
    private final Mode mode;

    @Schema(description = "Danh sách các vi phạm ngưỡng tồn kho (rỗng nếu không có vi phạm)")
    private final List<Violation> violations;

    @JsonIgnore
    @Schema(hidden = true)
    private final Instant checkedAt = Instant.now();

    @JsonIgnore
    @Schema(hidden = true)
    private final List<Observation> observations = new ArrayList<>();

    /** Kết quả tạm trong request; lịch sử chỉ ghi cấu hình/kết quả, không ghi số liệu tồn biến động. */
    public record Observation(String itemCode, String unit, Integer minOnHand, Integer maxOnHand,
                              BigDecimal onHand, BigDecimal quantity, BigDecimal afterQuantity,
                              Limit limit, boolean violated) { }

    @Schema(description = "True nếu chứng từ bị chặn nghiêm ngặt (mode=BLOCK và có ít nhất 1 vi phạm)")
    public boolean isBlocked() {
        return mode == Mode.BLOCK && !violations.isEmpty();
    }

    public void requireAllowed() {
        if (isBlocked()) {
            throw new BusinessException(violations.getFirst().message());
        }
    }

    @Schema(description = "Snapshot trạng thái cấu hình và số dư tồn kho phục vụ tích hợp PO")
    public record Snapshot(
            @Schema(description = "Chế độ kiểm soát hiện tại") Mode mode,
            @Schema(description = "Số dư Item ở tất cả kho trong company; không lọc site/kho/vị trí trên phiếu") List<BaseTransactionDTO> stock
    ) { }

    @Schema(description = "Chi tiết một vi phạm ngưỡng tồn kho Min hoặc Max")
    public record Violation(
            @Schema(description = "Id định danh của dòng giao dịch kiểm tra (checkId từ client)", example = "1001") Long checkId,
            @Schema(description = "Id của bản ghi dòng trong cơ sở dữ liệu nếu có", example = "1000000000101") Long id,
            @Schema(description = "Mức độ vi phạm: BLOCK (bị chặn) hoặc WARN (cảnh báo nhưng vẫn cho phép lưu)", example = "WARN") String severity,
            @Schema(description = "Mã hàng hóa/vật tư", example = "VT001") String itemCode,
            @Schema(description = "Mã nhà máy/site", example = "SITE01") String siteCode,
            @Schema(description = "Mã kho bãi", example = "KHO_TONG") String warehouseCode,
            @Schema(description = "Đơn vị tính cơ bản", example = "CAI") String unit,
            @Schema(description = "Tổng tồn thực tế của hàng hóa trên tất cả kho trong company trước giao dịch", example = "50") BigDecimal onHand,
            @Schema(description = "Tổng lượng xuất hoặc nhập của cùng hàng hóa trên phiếu, theo đơn vị gốc", example = "45") BigDecimal quantity,
            @Schema(description = "Tồn dự kiến: Min = available - tổng xuất; Max = onHand + tổng nhập", example = "5") BigDecimal afterQuantity,
            @Schema(description = "Ngưỡng tồn quy định (Min hoặc Max)", example = "10") BigDecimal threshold,
            @Schema(description = "Loại ngưỡng vi phạm (MIN hoặc MAX)", example = "MIN") Limit limit,
            @Schema(description = "Thông báo giải thích chi tiết đa ngôn ngữ", example = "Hàng hóa VT001: tổng tồn sau xuất 5 thấp hơn Min 10...") String message,
            @Schema(description = "Tồn khả dụng để kiểm Min: on_hand - allocated + phần giữ của chính GI; Max không dùng trường này") BigDecimal available,
            @Schema(description = "Tổng lượng đang giữ (allocated) tại thời điểm kiểm, theo đơn vị gốc; chỉ áp dụng Min") BigDecimal allocated
    ) {
        public Violation(Long checkId, Long id, String severity, String itemCode, String siteCode,
                         String warehouseCode, String unit, BigDecimal onHand, BigDecimal quantity,
                         BigDecimal afterQuantity, BigDecimal threshold, Limit limit, String message,
                         BigDecimal available) {
            this(checkId, id, severity, itemCode, siteCode, warehouseCode, unit, onHand, quantity,
                    afterQuantity, threshold, limit, message, available, null);
        }

        public Violation(Long checkId, Long id, String severity, String itemCode, String siteCode,
                         String warehouseCode, String unit, BigDecimal onHand, BigDecimal quantity,
                         BigDecimal afterQuantity, BigDecimal threshold, Limit limit, String message) {
            this(checkId, id, severity, itemCode, siteCode, warehouseCode, unit, onHand, quantity,
                    afterQuantity, threshold, limit, message, null);
        }

        public Violation(Long checkId, String itemCode, String siteCode, String warehouseCode, String unit,
                         BigDecimal onHand, BigDecimal quantity, BigDecimal afterQuantity, BigDecimal threshold,
                         Limit limit, String message) {
            this(checkId, null, null, itemCode, siteCode, warehouseCode, unit, onHand, quantity, afterQuantity, threshold, limit, message);
        }
    }
}
