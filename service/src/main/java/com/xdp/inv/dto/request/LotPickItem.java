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
    private Long lotId;
    private String lotCode;
    private Double quantity;
    private Double pick;
    private String unit;
    private Double unitCost;
    private Date expiredDate;

    public static LotPickItem of(LotMaster lot, Double quantity, Double pick) {
        return LotPickItem.builder().lotId(lot.getId()).lotCode(lot.getCode()).unit(lot.getUnit()).
                quantity(quantity).pick(pick).expiredDate(lot.getExpiredDate()).unitCost(lot.getUnitCost()).build();
    }

}
