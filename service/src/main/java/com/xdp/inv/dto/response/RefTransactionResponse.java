package com.xdp.inv.dto.response;

import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.CheckPeriodDTO;
import com.xdp.scm_inv.sdk.dto.erp.PeriodDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Thong tin du lieu chung
public class RefTransactionResponse {

    boolean isCompany;

    UnitInfo unitInfo;

    @Builder.Default
    Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

    @Builder.Default
    Map<Long, ItemDTO> itemDTOMap = new HashMap<>();

    @Builder.Default
    Map<Long, WarehouseDTO> warehouseDTOMap = new HashMap<>();

    @Builder.Default
    Map<Long, SiteDTO> siteDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, ItemSiteDTO> itemSiteDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, ItemWarehouseDTO> itemWarehouseDTOMap = new HashMap<>();

    @Builder.Default
    Map<Long, InvTransactionDTO> invTransactionDTOMap = new HashMap<>();

    @Builder.Default
    Map<Long, LotTransactionDTO> lotTransactionDTOMap = new HashMap<>();

    @Builder.Default
    Map<Long, LotMasterDTO> lotMasterDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, TransactionTypeDTO> transactionTypeDTOMap = new HashMap<>();

    // Du lieu map cua Base
    @Builder.Default
    Map<String, BaseTransactionDTO> baseTransactionDTOMap = new HashMap<>();

    // Du lieu map cua Ky ngan sach
    @Builder.Default
    Map<String, PeriodDTO> periodDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, CheckPeriodDTO> checkPeriodDTOMap = new HashMap<>();

    // Map code → itemId (Phuc vu quy doi ve cho GR)
    // @Builder.Default
    // Map<String, ItemBaseDTO> itemBaseDTOMap = new HashMap<>();

    // @Builder.Default
    // Map<String, Double> updateQuantityOtherMap = new HashMap<>();

    // @Builder.Default
    // Map<String, Double> updateOtherByMap = new HashMap<>();

    // @Builder.Default
    // Map<Long, Double> lotAvailableByMap = new HashMap<>();

    // @Builder.Default
    // Map<String, Double> lotAvailableKeyByMap = new HashMap<>();

    @Builder.Default
    List<LotMasterDTO> lotMasterDTOs = new CopyOnWriteArrayList<>();

    @Builder.Default
    List<InvAccountingDTO> invAccountingDTOs = new CopyOnWriteArrayList<>();

    @Builder.Default
    Set<Long> headerIds = ConcurrentHashMap.newKeySet();

    @Builder.Default
    Set<Long> deleteTransactionIds = ConcurrentHashMap.newKeySet();

    @Builder.Default
    BigDecimal totalAmount = BigDecimal.ZERO;

}
