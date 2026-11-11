package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

/**
 * SL 1 NVL/thanh pham da xuat ban (GI-SO) trong 1 ky, da gom (SUM) san theo item - dung cho cum
 * Gia thanh mrp-service (B11a - dieu chinh hoi to 632/155 khi mo khoa tinh lai ky da "Da tinh").
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
@Schema(description = "Tổng số lượng hàng hóa đã xuất bán trong kỳ")
public class SoldQuantityLineDTO {

    @Schema(description = "ID hàng hóa trong MD")
    private Long itemId;

    @Schema(description = "Mã hàng hóa lấy từ MD")
    private String itemCode;

    @Schema(description = "Tổng số lượng đã xuất bán trong kỳ")
    private BigDecimal quantitySold;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public SoldQuantityLineDTO(
            Long itemId, BigDecimal quantitySold) {
        this.itemId = itemId;
        this.quantitySold = quantitySold;
    }
}
