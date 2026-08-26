package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;

import java.math.BigDecimal;

/**
 * 1 dòng nguyên vật liệu, đã enrich thông tin hàng hóa (Tên hàng, Đơn vị tính) theo Mã hàng.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class ItemMaterialLineResponse {

    private Long id;
    private Long itemId;

    @Schema(description = "Mã hàng (nguyên vật liệu)")
    private Long materialItemId;
    @Schema(description = "Mã hàng")
    private String materialItemCode;
    @Schema(description = "Tên hàng - tự động hiển thị theo mã hàng")
    private String materialItemName;
    @Schema(description = "Đơn vị tính - tự động lấy theo mã hàng")
    private String materialItemUnit;

    @Schema(description = "Số lượng")
    private BigDecimal quantity;
    @Schema(description = "Tỷ lệ (%)")
    private BigDecimal ratio;

}
