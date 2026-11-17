package com.xdp.scm_inv.sdk.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.TransCoaDTO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.util.*;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class HeaderRequest {

    // ===== INPUT PRELOAD =====
    @Builder.Default
    Map<Long, LotMasterDTO> lotMasterMap = new HashMap<>();

    @Builder.Default
    Map<String, TransCoaDTO> transCoaMap = new HashMap<>();

    @Builder.Default
    Map<String, ItemWarehouseDTO> itemWarehouseMap = new HashMap<>();

    @Builder.Default
    Map<String, ItemSiteDTO> itemSiteMap = new HashMap<>();

    @Builder.Default
    Map<String, ItemDTO> itemDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, SiteDTO> siteDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, WarehouseDTO> warehouseDTOMap = new HashMap<>();

    /** Snapshot ma tai khoan cap la ACTIVE cua batch. */
    Set<String> postableAccountCodes;

    @Schema(description = "Is công ty")
    boolean isCompany;


    // ===== OUTPUT COLLECT =====
    @Schema(description = "Đầu phiếu")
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

    @Builder.Default
    Map<Long, BigDecimal> lotRemainMap = new HashMap<>();

    // ===== ERROR =====
    @Builder.Default
    Map<String, List<String>> errors = new HashMap<>();

}
