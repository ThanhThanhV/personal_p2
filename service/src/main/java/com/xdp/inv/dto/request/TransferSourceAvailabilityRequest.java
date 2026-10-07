package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Điều kiện tra tồn nguồn phục vụ màn hình TRANSFER")
public class TransferSourceAvailabilityRequest {

    @Schema(description = "Khóa tạm của dòng giao dịch để UI ghép request với response", example = "-1787819622236")
    Long checkId;

    @Schema(description = "ID phiếu TRANSFER hiện tại khi sửa; dùng để không trừ giữ chỗ của chính phiếu này",
            example = "69285")
    Long invHeaderId;

    @Schema(description = "ID hàng hóa; có thể thay bằng itemCode", example = "643885243717376")
    Long itemId;

    @Schema(description = "Mã hàng hóa; được ưu tiên khi truyền cùng itemId", example = "IP_ZIMJI_001")
    String itemCode;

    @Schema(description = "ID nhà máy dùng để lọc nguồn khi chưa chọn kho", example = "677102219674880")
    Long siteId;

    @Schema(description = "Mã nhà máy dùng để lọc nguồn khi chưa chọn kho", example = "NM_HP_01")
    String siteCode;

    @Schema(description = "ID kho nguồn; có thể thay bằng warehouseCode hoặc suy ra từ vị trí",
            example = "677102509389056")
    Long warehouseId;

    @Schema(description = "Mã kho nguồn; được ưu tiên khi truyền cùng warehouseId", example = "WH_HP_01")
    String warehouseCode;

    @Schema(description = "ID vị trí nguồn. Bắt buộc khi nhà máy quản lý vị trí; để trống khi quản lý theo kho",
            example = "677102509389057")
    Long locationId;

    @Schema(description = "Mã vị trí nguồn; có thể thay cho locationId", example = "ZONE1")
    String locationCode;

    @Schema(description = "Đơn vị UI đang chọn. Để trống để sử dụng đơn vị gốc của hàng hóa", example = "BAO")
    String unit;
}
