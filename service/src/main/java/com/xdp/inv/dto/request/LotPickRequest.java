package com.xdp.inv.dto.request;

import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotPickRequest {

    @Schema(description = "ID inv đầu phiếu")
    Long invHeaderId;

    @Schema(description = "ID transaction")
    Long transactionId;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    Long itemId;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    Long warehouseId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    Long siteId;

    @Schema(description = "Số lượng giao dịch")
    BigDecimal quantity;

    @Schema(description = "Đơn giá vốn vật tư")
    BigDecimal unitCost;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    String transCode; // GI-SO, GI-PROD, etc.

    @Schema(description = "Reason")
    String reason;

    @Schema(description = "Pick items")
    List<LotPickItem> pickItems;

    String allocationMethod; // FIFO, LIFO, FEFO, AVERAGE

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant pickExpiredDate; // Thời hạn pick (cho reserve)

    public static LotPickRequest pickGoodsReceiver(InvHeader header, InvTransaction transaction, Item item, List<LotPickItem> pickItems) {
        return LotPickRequest.builder()
                .itemCode(item.getCode())
                .itemId(transaction.getItemId())
                .invHeaderId(header.getId())
                .transactionId(transaction.getId())
                .pickExpiredDate(header.getExpiredDate())
                .siteId(transaction.getSiteId())
                .warehouseId(transaction.getWarehouseId())
                .quantity(transaction.getQuantity())
                .allocationMethod(item.getPricingMethod())
                .unit(transaction.getUnit())
                .unitCost(transaction.getUnitCost())
                .transCode(header.getTransCode())
                .pickItems(pickItems).build();
    }

}
