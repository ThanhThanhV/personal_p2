package com.xdp.inv.dto.request;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.Item;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.time.Instant;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class LotPickRequest {

    @Schema(description = "ID inv đầu phiếu")
    private Long invHeaderId;
    @Schema(description = "ID transaction")
    private Long transactionId;
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;
    @Schema(description = "Mã kho hàng")
    private String warehouseCode;
    @Schema(description = "Mã nhà máy / chi nhánh")
    private String siteCode;
    @Schema(description = "Số lượng giao dịch")
    private Double quantity;
    @Schema(description = "Đơn giá vốn vật tư")
    private Double unitCost;
    @Schema(description = "Đơn vị tính giao dịch")
    private String unit;
    private String transCode; // GI-SO, GI-PROD, etc.
    @Schema(description = "Reason")
    private String reason;
    @Schema(description = "Pick items")
    private List<LotPickItem> pickItems;
    private String allocationMethod; // FIFO, LIFO, FEFO, AVERAGE

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant pickExpiredDate; // Thời hạn pick (cho reserve)

    public static LotPickRequest pickGoodsReceiver(InvHeader header, InvTransaction transaction, Item item, List<LotPickItem> pickItems) {
        return LotPickRequest.builder()
                .itemCode(item.getCode())
                .invHeaderId(header.getId())
                .transactionId(transaction.getId())
                .pickExpiredDate(header.getExpiredDate())
                .siteCode(transaction.getSiteCode())
                .warehouseCode(transaction.getWarehouseCode())
                .quantity(transaction.getQuantity())
                .allocationMethod(item.getPricingMethod())
                .unit(transaction.getUnit())
                .unitCost(transaction.getUnitCost())
                .transCode(header.getTransCode())
                .pickItems(pickItems).build();
    }

}
