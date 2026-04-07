package com.xdp.scm_inv.sdk.dto;

import com.xdp.scm_inv.sdk.dto.response.LotInventoryResponse;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Thong tin Lot
public class LotInventoryDTO extends XDPBaseDTO {

    Long transactionId;

    Long siteId;

    Long warehouseId;

    Long itemId;

    Long headerId;

    String headerCode;

    Long lotId;

    String unit;

    Double initQuantity;

    Double availableQuantity;

    Double grQuantity;

    Double giQuantity;

    Double mergeIn;

    Double mergeOut;

    Double splitIn;

    Double splitOut;

    Double adjustIn;

    Double adjustOut;

    Double transferIn;

    Double transferOut;

    public static LotInventoryDTO toDTO(LotInventoryResponse response) {
        return LotInventoryDTO.builder()
                .transactionId(response.getItemId())
                .siteId(response.getSiteId())
                .warehouseId(response.getWarehouseId())
                .itemId(response.getItemId())
                .headerId(response.getHeaderId())
                .headerCode(response.getHeaderCode())
                .lotId(response.getLotId())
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
