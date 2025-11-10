package com.xdp.scm_inv.sdk.dto.response;

import com.xdp.scm_inv.sdk.dto.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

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
    Map<String, ItemSiteDTO> itemSiteDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<String, ItemWarehouseDTO> itemWarehouseDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<String, LotMasterDTO> lotMasterDTOMap = new ConcurrentHashMap<>();

}
