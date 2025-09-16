package com.xdp.inv.dto.request;

import com.xdp.inv.dto.LotTransactionDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.List;
import java.util.Set;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransactionTransferRequest {

    Long invHeaderId;

    Long siteId;

    Long warehouseId;

    Long toWarehouseId;

    List<LotTransactionDTO> lotTransactionDTOs;

}
