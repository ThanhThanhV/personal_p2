package com.xdp.scm_inv.sdk.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Thong tin giao dich
public class BaseTransactionDTO extends XDPBaseDTO {

    Long id;         // Nếu null => insert, !=null => update

    Long checkId;

    Long itemId;

    Long warehouseId;

    Long siteId;

    String unit;

    Double quantity;

    String refHeaderCode;

    String refCode;

    Long refId;

    @Builder.Default
    BigDecimal totalAmount = BigDecimal.ZERO;

}
