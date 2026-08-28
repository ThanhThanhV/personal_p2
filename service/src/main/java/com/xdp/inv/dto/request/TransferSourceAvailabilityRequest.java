package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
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

    @NotNull
    @Schema(description = "ID hàng hóa", example = "643885243717376", requiredMode = Schema.RequiredMode.REQUIRED)
    Long itemId;

    @NotNull
    @Schema(description = "ID kho nguồn; nhà máy được suy ra từ kho", example = "677102509389056",
            requiredMode = Schema.RequiredMode.REQUIRED)
    Long warehouseId;

    @Schema(description = "ID vị trí nguồn. Bắt buộc khi nhà máy quản lý vị trí; để trống khi quản lý theo kho",
            example = "677102509389057")
    Long locationId;

    @Schema(description = "Đơn vị UI đang chọn. Để trống để sử dụng đơn vị gốc của hàng hóa", example = "BAO")
    String unit;
}
