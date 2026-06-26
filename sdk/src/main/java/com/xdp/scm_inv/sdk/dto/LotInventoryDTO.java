package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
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

    @Schema(description = "ID transaction")
    Long transactionId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "ID đầu phiếu")
    Long headerId;

    @Schema(description = "Đầu phiếu mã")
    String headerCode;

    @Schema(description = "Mã lô hàng")
    String lotCode;

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Init số lượng")
    Double initQuantity;

    @Schema(description = "Available số lượng")
    Double availableQuantity;

    @Schema(description = "Nhập kho (GR) số lượng")
    Double grQuantity;

    @Schema(description = "Xuất kho (GI) số lượng")
    Double giQuantity;

    @Schema(description = "Merge in")
    Double mergeIn;

    @Schema(description = "Merge out")
    Double mergeOut;

    @Schema(description = "Split in")
    Double splitIn;

    @Schema(description = "Split out")
    Double splitOut;

    @Schema(description = "Adjust in")
    Double adjustIn;

    @Schema(description = "Adjust out")
    Double adjustOut;

    @Schema(description = "Điều chuyển in")
    Double transferIn;

    @Schema(description = "Điều chuyển out")
    Double transferOut;

    public static LotInventoryDTO toDTO(LotInventoryResponse response) {
        return LotInventoryDTO.builder()
                .transactionId(response.getTransactionId())
                .siteCode(response.getSiteCode())
                .warehouseCode(response.getWarehouseCode())
                .itemCode(response.getItemCode())
                .headerId(response.getHeaderId())
                .headerCode(response.getHeaderCode())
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
