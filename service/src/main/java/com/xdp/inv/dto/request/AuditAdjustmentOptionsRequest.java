package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.*;
import lombok.Getter;
import lombok.Setter;

import java.util.LinkedHashSet;
import java.util.Set;

/** Bo loc dung chung cho desktop/mobile chon nguon dieu chinh kiem ke. */
@Getter
@Setter
public class AuditAdjustmentOptionsRequest {
    @NotBlank
    @Pattern(regexp = "ADJ-IN|ADJ-OUT")
    @Schema(description = "Chiều điều chỉnh: tăng ADJ-IN hoặc giảm ADJ-OUT", example = "ADJ-OUT", requiredMode = Schema.RequiredMode.REQUIRED)
    private String direction;

    @Size(max = 100)
    @Schema(description = "Tìm mã kiểm kê chứa chuỗi này")
    private String auditCode;

    @Size(max = 50)
    @Schema(description = "Các mã kiểm kê đã chọn để lấy dòng từ nhiều phiếu. API danh sách phiếu có thể bỏ trống; API chi tiết bắt buộc chọn ít nhất một mã.")
    private Set<@NotBlank @Size(max = 100) String> auditCodes = new LinkedHashSet<>();

    @Size(max = 100)
    private String itemCode;
    @Size(max = 100)
    private String lotCode;
    @Positive
    private Long siteId;
    @Positive
    private Long warehouseId;
    @Positive
    @Schema(description = "Lọc vị trí của dòng kiểm kê")
    private Long locationId;

}
