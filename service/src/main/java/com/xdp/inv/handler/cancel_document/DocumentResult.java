package com.xdp.inv.handler.cancel_document;

import com.xdp.inv.model.InvAccounting;
import com.xdp.inv.model.InvHeader;
import com.xdp.inv.model.InvTransaction;
import com.xdp.inv.model.LotTransaction;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_po.sdk.dto.RefUsagePoDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.ArrayList;
import java.util.List;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class DocumentResult {

    @Builder.Default
    List<InvHeader> headers = new ArrayList<>();

    @Builder.Default
    List<InvTransaction> transactions = new ArrayList<>();

    @Builder.Default
    List<InvAccounting> accountings = new ArrayList<>();

    @Builder.Default
    List<LotTransaction> lotTransactions = new ArrayList<>();

    @Builder.Default
    List<ItemSiteDTO> itemSites = new ArrayList<>();

    @Builder.Default
    List<ItemSiteHistoryDTO> itemSiteHistories = new ArrayList<>();

    @Builder.Default
    List<ItemWarehouseDTO> itemWarehouses = new ArrayList<>();

    @Builder.Default
    List<ItemWarehouseHistoryDTO> itemWarehouseHistories = new ArrayList<>();

    @Builder.Default
    List<LotMasterDTO> lotMasters = new ArrayList<>();

    @Builder.Default
    List<LotHistoryDTO> lotHistories = new ArrayList<>();

    @Builder.Default
    List<RefUsagePoDTO> poRefUsages = new ArrayList<>();

}
