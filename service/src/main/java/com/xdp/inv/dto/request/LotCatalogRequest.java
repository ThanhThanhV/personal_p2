package com.xdp.inv.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Data;

import java.time.Instant;

@Data
@Schema(name = "LotCatalogRequest", description = "Payload khai báo trực tiếp một mã lô thủ công và khoảng thời gian sử dụng")
public class LotCatalogRequest {
    @NotBlank
    @Size(max = 100)
    @Schema(description = "Mã ghi vào LotMaster khi nhập kho; duy nhất trong company",
            example = "FG-2026-09", requiredMode = Schema.RequiredMode.REQUIRED)
    private String code;

    @Size(max = 255)
    @Schema(description = "Tên hiển thị", example = "Lô thành phẩm tháng 09/2026")
    private String name;

    @Schema(description = "Mô tả hoặc ghi chú")
    private String description;

    @NotNull
    @Schema(description = "Thời điểm bắt đầu hiệu lực, có bao gồm mốc này", example = "2026-09-01T00:00:00Z",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private Instant validFrom;

    @NotNull
    @Schema(description = "Thời điểm kết thúc loại trừ; phải lớn hơn validFrom", example = "2026-10-01T00:00:00Z",
            requiredMode = Schema.RequiredMode.REQUIRED)
    private Instant validTo;

    @Schema(description = "Thời điểm sản xuất tùy chọn", example = "2026-09-01T00:00:00Z")
    private Instant manufacturedAt;
    @Schema(description = "Thời điểm hết hạn tùy chọn; không được trước manufacturedAt", example = "2027-09-01T00:00:00Z")
    private Instant expiredAt;

    @Min(0)
    @Max(1)
    @Schema(description = "Trạng thái sử dụng: 1 hoạt động, 0 ngừng hoạt động; khi tạo bỏ trống mặc định 1",
            allowableValues = {"0", "1"}, example = "1")
    private Integer status;
}
