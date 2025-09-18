package com.xdp.inv.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Thong tin Dieu chuyen Giao dich Lo
public class LotTransactionTransferDTO {

    // Id cua ban ghi dieu chuyen
    Long id;

    String refType;

    String refCode;

    // Nha may dieu chuyen den
    Long siteId;

    // Kho dieu chuyen den
    Long warehouseId;

    String unit;

    Double quantity;

    Double unitCost;

}
