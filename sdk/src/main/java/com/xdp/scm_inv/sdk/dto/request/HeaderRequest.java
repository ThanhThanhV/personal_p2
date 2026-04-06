package com.xdp.scm_inv.sdk.dto.request;

import com.xdp.scm_inv.sdk.dto.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.*;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class HeaderRequest {

    InvHeaderDTO header;

    @Builder.Default
    List<InvHeaderDTO> headers = new ArrayList<>();

    @Builder.Default
    List<InvTransactionDTO> invTransactions = new ArrayList<>();

    @Builder.Default
    List<InvAccountingDTO> invAccountings = new ArrayList<>();

    @Builder.Default
    List<LotTransactionDTO> lotTransactions = new ArrayList<>();

    @Builder.Default
    List<ItemWarehouseDTO> itemWarehouses = new ArrayList<>();

    @Builder.Default
    List<ItemWarehouseHistoryDTO> itemWarehouseHistories = new ArrayList<>();

    @Builder.Default
    List<ItemSiteDTO> itemSites = new ArrayList<>();

    @Builder.Default
    List<ItemSiteHistoryDTO> itemSiteHistories = new ArrayList<>();

    @Builder.Default
    List<LotMasterDTO> lotMasters = new ArrayList<>();

    @Builder.Default
    List<LotHistoryDTO> lotHistories = new ArrayList<>();

    @Builder.Default
    Set<Long> refIds = new HashSet<>();

}
