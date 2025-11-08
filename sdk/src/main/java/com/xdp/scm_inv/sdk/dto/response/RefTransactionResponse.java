package com.xdp.scm_inv.sdk.dto.response;

import com.xdp.scm_inv.sdk.dto.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Collections;
import java.util.Map;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Thong tin du lieu chung
public class RefTransactionResponse {

    @Builder.Default
    Map<Long, ItemDTO> itemDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<Long, WarehouseDTO> warehouseDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<String, ItemWarehouseDTO> itemWarehouseDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<Long, InvTransactionDTO> existTransactionDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<Long, LotTransactionDTO> lotTransactionDTOMap = Collections.emptyMap();

}
