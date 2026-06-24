package com.xdp.inv.dto.request;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.dto.response.PickItem;
import com.xdp.inv.model.LotMaster;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotPickItem implements PickItem {

    @Schema(description = "ID lô hàng")
    Long lotId;

    @Schema(description = "Mã số lô hàng")
    String lotCode;

    @Schema(description = "Số lượng giao dịch")
    Double quantity;

    @Schema(description = "Pick")
    Double pick;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Phương pháp tính giá vốn (AVERAGE, FIFO, LOT...)")
    String pricingMethod;

    @Schema(description = "Đơn giá vốn vật tư")
    Double unitCost;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày hết hạn giao dịch")
    Instant expiredDate;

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
