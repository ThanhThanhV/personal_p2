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
