package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.dto.response.LotInventoryResponse;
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
// Thong tin Lot
public class LotInventoryDTO extends XDPBaseDTO {

    @Schema(description = "ID transaction")
    Long transactionId;

    @Schema(description = "Internal site or branch ID associated with the inventory transaction")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "Internal warehouse ID associated with the inventory transaction")
    Long warehouseId;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    @Schema(description = "Internal warehouse-location ID; null when inventory is managed directly at warehouse level")
    Long locationId;

    @Schema(description = "Internal item ID associated with the lot inventory record")
    Long itemId;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "ID đầu phiếu")
    Long headerId;

    @Schema(description = "Đầu phiếu mã")
    String headerCode;

    @Schema(description = "Internal lot-master ID represented by this inventory summary")
    Long lotId;

    @Schema(description = "Mã lô hàng")
    String lotCode;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Init số lượng")
    BigDecimal initQuantity;

    @Schema(description = "Available số lượng")
    BigDecimal availableQuantity;

    @Schema(description = "Nhập kho (GR) số lượng")
    BigDecimal grQuantity;

    @Schema(description = "Xuất kho (GI) số lượng")
    BigDecimal giQuantity;

    @Schema(description = "Merge in")
    BigDecimal mergeIn;

    @Schema(description = "Merge out")
    BigDecimal mergeOut;

    @Schema(description = "Split in")
    BigDecimal splitIn;

    @Schema(description = "Split out")
    BigDecimal splitOut;

    @Schema(description = "Adjust in")
    BigDecimal adjustIn;

    @Schema(description = "Adjust out")
    BigDecimal adjustOut;

    @Schema(description = "Điều chuyển in")
    BigDecimal transferIn;

    @Schema(description = "Điều chuyển out")
    BigDecimal transferOut;

    public static LotInventoryDTO toDTO(LotInventoryResponse response) {
        return LotInventoryDTO.builder()
                .transactionId(response.getTransactionId())
                .siteId(response.getSiteId())
                .siteCode(response.getSiteCode())
                .warehouseId(response.getWarehouseId())
                .warehouseCode(response.getWarehouseCode())
                .locationId(response.getLocationId())
                .itemId(response.getItemId())
                .itemCode(response.getItemCode())
                .headerId(response.getHeaderId())
                .headerCode(response.getHeaderCode())
                .lotId(response.getLotId())
                .lotCode(response.getLotCode())
                .unit(response.getUnit())
                .initQuantity(response.getInitQuantity())
                .availableQuantity(response.getAvailableQuantity())
                .grQuantity(response.getGrQuantity())
                .giQuantity(response.getGiQuantity())
                .mergeIn(response.getMergeIn())
                .mergeOut(response.getMergeOut())
                .splitIn(response.getSplitIn())
                .splitOut(response.getSplitOut())
                .adjustIn(response.getAdjustIn())
                .adjustOut(response.getAdjustOut())
                .transferIn(response.getTransferIn())
                .transferOut(response.getTransferOut())
                .build();
    }

}
