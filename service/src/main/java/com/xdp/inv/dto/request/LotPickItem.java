package com.xdp.inv.dto.request;

import com.xdp.inv.dto.response.PickItem;
import com.xdp.inv.model.LotMaster;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotPickItem implements PickItem {

    Long lotId;

    String lotCode;

    Double quantity;

    Double pick;

    String unit;

    String pricingMethod;

    Double unitCost;

    Date expiredDate;

    public static LotPickItem of(LotMaster lot, Double quantity, Double pick) {
        return LotPickItem.builder()
                .lotId(lot.getId())
                .lotCode(lot.getCode())
                .unit(lot.getUnit())
                .unit(lot.getUnit())
                .quantity(quantity)
                .pick(pick)
                .expiredDate(lot.getExpiredDate())
                .unitCost(lot.getUnitCost())
                .build();
    }

}
