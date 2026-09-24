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

/**
 * Dieu kien doc commitment vat tu cua mot hoac nhieu lenh san xuat.
 *
 * <p>excludeHeaderId duoc dung khi sua, gui duyet hoac phe duyet mot phieu kho.
 * Gia tri nay ngan phieu dang xu ly tu tru lap chinh so luong cua no.</p>
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Schema(
        name = "PrdMatCommitmentSearch",
        description = "Điều kiện tổng hợp lượng nguyên vật liệu đã giữ, đã xuất, đang chờ nhập trả "
                + "và đã nhập trả theo danh sách lệnh sản xuất.")
public class PrdMatCommitmentSearch {

    @NotEmpty
    @Size(max = 100)
    @ArraySchema(
            schema = @Schema(type = "integer", format = "int64", example = "677118891727616"),
            minItems = 1,
            maxItems = 100,
            arraySchema = @Schema(
                    description = "Các ID lệnh sản xuất cần đối soát",
                    requiredMode = Schema.RequiredMode.REQUIRED
            )
    )
    private List<@NotNull Long> prdOrdIds;

    @Schema(
            description = "ID phiếu kho cần loại khỏi tổng; dùng khi sửa để không tự trừ lượng cũ của chính phiếu",
            example = "677118891727700"
    )
    private Long excludeHeaderId;
}
