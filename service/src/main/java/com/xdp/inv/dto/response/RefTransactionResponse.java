package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_inv.sdk.dto.erp.CheckPeriodDTO;
import com.xdp.scm_inv.sdk.dto.erp.PeriodDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.*;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Thong tin du lieu chung
public class RefTransactionResponse {

    @Schema(description = "Is công ty")
    boolean isCompany;

    @Schema(description = "Unit thông tin")
    UnitInfo unitInfo;

    @Builder.Default
    Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

    @Builder.Default
    Map<String, ItemDTO> itemDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, WarehouseDTO> warehouseDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, WarehouseLocationDTO> warehouseLocationDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, SiteDTO> siteDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, ItemSiteDTO> itemSiteDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, ItemWarehouseDTO> itemWarehouseDTOMap = new HashMap<>();

    @Builder.Default
    Map<Long, InvTransactionDTO> invTransactionDTOMap = new HashMap<>();

    @Builder.Default
    Map<Long, LotTransactionDTO> lotTransactionDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, LotMasterDTO> lotMasterDTOMap = new HashMap<>();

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

    @Builder.Default
    List<LotMasterDTO> lotMasterDTOs = new ArrayList<>();

    @Builder.Default
    List<InvAccountingDTO> invAccountingDTOs = new ArrayList<>();

    @Builder.Default
    Set<Long> headerIds = new HashSet<>();

    @Builder.Default
    Set<Long> deleteTransactionIds = new HashSet<>();

    @Builder.Default
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount = BigDecimal.ZERO;

}
