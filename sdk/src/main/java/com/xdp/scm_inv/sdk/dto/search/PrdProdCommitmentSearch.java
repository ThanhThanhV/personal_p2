package com.xdp.scm_inv.sdk.dto.search;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/** Dieu kien tong hop commitment nhap thanh pham theo lenh san xuat. */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Schema(
        name = "PrdProdCommitmentSearch",
        description = "Điều kiện tổng hợp lượng thành phẩm đang giữ và đã nhập theo lệnh sản xuất.")
public class PrdProdCommitmentSearch {

    @NotEmpty
    @Size(max = 100)
    @ArraySchema(
            schema = @Schema(type = "integer", format = "int64", example = "677118891727616"),
            minItems = 1,
            maxItems = 100,
            arraySchema = @Schema(
                    description = "Các ID lệnh sản xuất cần đối soát",
                    requiredMode = Schema.RequiredMode.REQUIRED))
    private List<@NotNull Long> prdOrdIds;

    @Schema(
            description = "ID phiếu kho cần loại khỏi tổng khi sửa, gửi duyệt hoặc phê duyệt",
            example = "677118891727700")
    private Long excludeHeaderId;
}
