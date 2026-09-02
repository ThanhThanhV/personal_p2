package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Điều kiện chọn từng bước để tìm các nguồn có tồn cho TRANSFER")
public class TransferSourceOptionsRequest {

    @Schema(description = "Khóa tạm của dòng UI; được trả lại trên mọi tổ hợp nguồn tìm thấy")
    Long checkId;

    @Schema(description = "ID phiếu hiện tại khi sửa để loại trừ pending của chính phiếu")
    Long invHeaderId;

    @Schema(description = "ID hàng hóa; có thể để trống khi mới chọn kho")
    Long itemId;

    @Schema(description = "Mã hàng hóa; có thể dùng thay itemId")
    String itemCode;

    @Schema(description = "ID nhà máy để giới hạn danh sách nguồn")
    Long siteId;

    @Schema(description = "Mã nhà máy để giới hạn danh sách nguồn")
    String siteCode;

    @Schema(description = "ID kho; có thể để trống khi mới chọn hàng hóa hoặc đã chọn vị trí")
    Long warehouseId;

    @Schema(description = "Mã kho; có thể dùng thay warehouseId")
    String warehouseCode;

    @Schema(description = "ID vị trí; nếu có sẽ tự xác định kho")
    Long locationId;

    @Schema(description = "Mã vị trí; có thể dùng thay locationId và tự xác định kho")
    String locationCode;

    @Schema(description = "Đơn vị UI chọn; chỉ dùng khi đã có itemId")
    String unit;

    @Builder.Default
    @Min(1)
    @Max(200)
    @Schema(description = "Số tổ hợp nguồn tối đa trả về", defaultValue = "100", maximum = "200")
    Integer limit = 100;
}
