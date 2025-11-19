package com.xdp.scm_inv.sdk.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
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

    // Vi tri
    Long locationId;

    String unit;

    Double quantity;

    Double unitCost;

}
