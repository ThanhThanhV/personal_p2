package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PROTECTED)
// Thong tin giao dich
public class AdjustTransactionDTO {

    @Deprecated
    @Schema(description = "ID lô hàng")
    Long lotId;

    @Schema(description = "Mã lô hàng")
    String lotCode;

    // Loai dieu chinh (Tang/Giam)
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    // So luong dieu chinh
    @Schema(description = "Số lượng giao dịch")
    Double quantity;

    // So luong goc cua lo
    @Schema(description = "Lô hàng available")
    Double lotAvailable;

    // Don gia goc cua lo
    @Schema(description = "Lô hàng unit giá vốn")
    BigDecimal lotUnitCost;

    // Don gia dieu chinh
    @Schema(description = "Đơn giá vốn vật tư")
    BigDecimal unitCost;

    // Gia tri chenh lech
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount;

    // Gia tri dieu chinh
    @Schema(description = "Giá trị chênh lệch điều chỉnh")
    BigDecimal adjustDiffAmount;

}
