package com.xdp.inv.dto.request;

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

    Long invHeaderId;

    Long siteId;

    Long toSiteId;

    Long warehouseId;

    Long toWarehouseId;

    Long toLocationId;

    List<LotTransactionDTO> lotTransactionDTOs;

}
