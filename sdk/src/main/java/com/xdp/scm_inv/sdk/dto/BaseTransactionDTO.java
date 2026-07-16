package com.xdp.scm_inv.sdk.dto;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PROTECTED)
// Thong tin giao dich
public class BaseTransactionDTO extends XDPBaseDTO {

    Long id;

    Long checkId;

    Long itemId;

    String itemCode;

    String itemName;

    String itemType;

    String unitBase;

    Long warehouseId;

    String warehouseCode;

    String warehouseName;

    Long locationId;

    String locationCode;

    String locationName;

    Long lotId;

    String lotCode;

    Long siteId;

    String siteCode;

    String siteName;

    String unit;

    BigDecimal quantity;

    BigDecimal baseQuantity;

    BigDecimal rate;

    Long headerId;

    String headerCode;

    String refHeaderCode;

    String refCode;

    Long refId;

    @Builder.Default
    BigDecimal totalAmount = BigDecimal.ZERO;

    @Builder.Default
    Map<String, Object> data = new HashMap<>();

    @Builder.Default
    List<InfoExchangeDTO> infoExchanges = new ArrayList<>();

}
