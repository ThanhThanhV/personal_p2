package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransactionTransferRequest {

    @Schema(description = "ID inv đầu phiếu")
    Long invHeaderId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "Mã to nhà máy")
    String toSiteCode;

    @Schema(description = "Mã kho hàng")
    String warehouseCode;

    @Schema(description = "Mã to kho")
    String toWarehouseCode;

    @Schema(description = "Mã to location")
    String toLocationCode;

    @Schema(description = "Danh sách giao dịch lô chi tiết")
    List<LotTransactionDTO> lotTransactionDTOs;

}
