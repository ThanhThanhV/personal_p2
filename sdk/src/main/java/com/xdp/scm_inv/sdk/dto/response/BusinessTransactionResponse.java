package com.xdp.scm_inv.sdk.dto.response;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemSiteDTO;
import com.xdp.scm_inv.sdk.dto.ItemWarehouseDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;


@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class BusinessTransactionResponse {

    @Builder.Default
    Map<Long, InvTransactionDTO> invTransactionDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<Long, LotTransactionDTO> lotTransactionDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<String, ItemSiteDTO> itemSiteDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, ItemWarehouseDTO> itemWarehouseDTOMap = new ConcurrentHashMap<>();

}
