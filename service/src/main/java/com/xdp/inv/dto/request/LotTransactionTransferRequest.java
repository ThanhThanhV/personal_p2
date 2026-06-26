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

    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "ID to nhà máy")
    Long toSiteId;

    @Schema(description = "ID kho hàng")
    Long warehouseId;

    @Schema(description = "ID to kho")
    Long toWarehouseId;

    @Schema(description = "ID to location")
    Long toLocationId;

    @Schema(description = "Danh sách giao dịch lô chi tiết")
    List<LotTransactionDTO> lotTransactionDTOs;

}
