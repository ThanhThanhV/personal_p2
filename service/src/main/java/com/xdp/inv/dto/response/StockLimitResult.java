package com.xdp.inv.dto.response;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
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
            @Schema(description = "Danh sách số dư tồn kho thực tế theo điều kiện lọc") List<BaseTransactionDTO> stock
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
            @Schema(description = "Số lượng tồn kho thực tế trước giao dịch", example = "50") BigDecimal onHand,
            @Schema(description = "Số lượng giao dịch (nhu cầu xuất hoặc lượng nhập)", example = "45") BigDecimal quantity,
            @Schema(description = "Số lượng tồn kho dự kiến sau giao dịch", example = "5") BigDecimal afterQuantity,
            @Schema(description = "Ngưỡng tồn quy định (Min hoặc Max)", example = "10") BigDecimal threshold,
            @Schema(description = "Loại ngưỡng vi phạm (MIN hoặc MAX)", example = "MIN") Limit limit,
            @Schema(description = "Thông báo giải thích chi tiết đa ngôn ngữ", example = "Hàng hóa VT001 tại kho KHO_TONG: tồn sau xuất 5 chạm hoặc thấp hơn Min 10...") String message
    ) {
        public Violation(Long checkId, String itemCode, String siteCode, String warehouseCode, String unit,
                         BigDecimal onHand, BigDecimal quantity, BigDecimal afterQuantity, BigDecimal threshold,
                         Limit limit, String message) {
            this(checkId, null, null, itemCode, siteCode, warehouseCode, unit, onHand, quantity, afterQuantity, threshold, limit, message);
        }
    }
}
