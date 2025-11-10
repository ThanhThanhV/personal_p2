package com.xdp.scm_inv.sdk.dto.response;

import com.xdp.scm_inv.sdk.dto.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Thong tin du lieu chung
public class RefTransactionResponse {

    @Builder.Default
    Map<Long, List<InfoMessageDTO>> infoMessages = new ConcurrentHashMap<>();

    @Builder.Default
    Map<Long, ItemDTO> itemDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<Long, WarehouseDTO> warehouseDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<String, ItemSiteDTO> itemSiteDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<String, ItemWarehouseDTO> itemWarehouseDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<Long, InvTransactionDTO> invTransactionDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<Long, LotTransactionDTO> lotTransactionDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<Long, LotMasterDTO> lotMasterDTOMap = new ConcurrentHashMap<>();

    // Du lieu map cua Base
    @Builder.Default
    Map<String, BaseTransactionDTO> baseTransactionDTOMap = new ConcurrentHashMap<>();

    // Map code → itemId (Phuc vu quy doi ve cho GR)
    @Builder.Default
    Map<String, ItemBaseDTO> itemBaseDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<String, Double> updateQuantityOtherMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<String, Double> updateOtherByMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<Long, Double> lotAvailableByMap = new ConcurrentHashMap<>();

    @Builder.Default
    List<LotMasterDTO> lotMasterDTOs = new ArrayList<>();

}
