package com.xdp.scm_inv.sdk.dto;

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

    Long lotId;

    // Loai dieu chinh (Tang/Giam)
    String type;

    // So luong dieu chinh
    Double quantity;

    // So luong goc cua lo
    Double lotAvailable;

    // Don gia goc cua lo
    @Builder.Default
    BigDecimal lotUnitCost = BigDecimal.ZERO;

    // Don gia dieu chinh
    @Builder.Default
    BigDecimal unitCost = BigDecimal.ZERO;

    // Gia tri chenh lech
    @Builder.Default
    BigDecimal totalAmount = BigDecimal.ZERO;

    // Gia tri dieu chinh
    @Builder.Default
    BigDecimal adjustDiffAmount = BigDecimal.ZERO;

}
