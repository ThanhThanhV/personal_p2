/*
package com.xdp.scm_inv.sdk.dto.response;

import com.xdp.scm_inv.sdk.dto.*;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;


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

    @Builder.Default
    Map<Long, ItemDTO> itemDTOMap = Collections.emptyMap();

    // Map code → itemId (Phuc vu quy doi ve cho GR)
    @Builder.Default
    Map<String, ItemBaseDTO> itemBaseDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<String, Double> updateQuantityOtherMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<String, Double> updateOtherByMap = new ConcurrentHashMap<>();

    @Builder.Default
    List<InvAccountingDTO> invAccountingDTOs = new CopyOnWriteArrayList<>();

    @Builder.Default
    Set<Long> deleteIds = ConcurrentHashMap.newKeySet();

    @Builder.Default
    Set<Long> deleteTransactionIds = ConcurrentHashMap.newKeySet();

}
*/
