package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.erp.CheckPeriodDTO;
import com.xdp.scm_inv.sdk.dto.erp.PeriodDTO;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.scm_inv.sdk.dto.*;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.Collections;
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
    Map<Long, List<InfoMessageDTO>> infoMessages = new ConcurrentHashMap<>();

    @Builder.Default
    Map<Long, ItemDTO> itemDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<Long, WarehouseDTO> warehouseDTOMap = Collections.emptyMap();

    @Builder.Default
    Map<Long, SiteDTO> siteDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<String, ItemSiteDTO> itemSiteDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<String, ItemWarehouseDTO> itemWarehouseDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<Long, InvTransactionDTO> invTransactionDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<Long, InvTransactionDTO> processInvTransactionDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<Long, LotTransactionDTO> lotTransactionDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<Long, LotMasterDTO> lotMasterDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<String, TransactionTypeDTO> transactionTypeDTOMap = new ConcurrentHashMap<>();

    // Du lieu map cua Base
    @Builder.Default
    Map<String, BaseTransactionDTO> baseTransactionDTOMap = new ConcurrentHashMap<>();

    // Du lieu map cua Ky ngan sach
    @Builder.Default
    Map<String, PeriodDTO> periodDTOMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<String, CheckPeriodDTO> checkPeriodDTOMap = new ConcurrentHashMap<>();

    // Map code → itemId (Phuc vu quy doi ve cho GR)
    // @Builder.Default
    // Map<String, ItemBaseDTO> itemBaseDTOMap = new ConcurrentHashMap<>();

    // @Builder.Default
    // Map<String, Double> updateQuantityOtherMap = new ConcurrentHashMap<>();

    // @Builder.Default
    // Map<String, Double> updateOtherByMap = new ConcurrentHashMap<>();

    @Builder.Default
    Map<Long, Double> lotAvailableByMap = Collections.emptyMap();

    @Builder.Default
    Map<String, Double> lotAvailableKeyByMap = Collections.emptyMap();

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
