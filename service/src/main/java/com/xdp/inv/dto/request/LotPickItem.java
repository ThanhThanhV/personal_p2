package com.xdp.inv.dto.request;

import com.xdp.inv.dto.response.PickItem;
import com.xdp.inv.model.LotMaster;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotPickItem implements PickItem {

    @Schema(description = "ID lô hàng")
    Long lotId;

    @Schema(description = "Mã số lô hàng")
    String lotCode;

    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    @Schema(description = "Pick")
    BigDecimal pick;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Phương pháp tính giá vốn (AVERAGE, FIFO, LOT...)")
    String pricingMethod;

    @Schema(description = "Đơn giá vốn vật tư")
    BigDecimal unitCost;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày hết hạn giao dịch")
    Instant expiredDate;

    public static LotPickItem of(LotMaster lot, BigDecimal quantity, BigDecimal pick) {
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
