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
    Map<Long, WarehouseDTO> warehouseDTOByIdMap = new HashMap<>();

    @Builder.Default
    Map<String, WarehouseLocationDTO> warehouseLocationDTOMap = new HashMap<>();

    @Builder.Default
    Map<Long, WarehouseLocationDTO> warehouseLocationDTOByIdMap = new HashMap<>();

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

    public void setWarehouseDTOMap(Map<String, WarehouseDTO> warehouseDTOMap) {
        this.warehouseDTOMap = warehouseDTOMap == null ? new HashMap<>() : warehouseDTOMap;
        this.warehouseDTOByIdMap = indexWarehousesById(this.warehouseDTOMap.values());
    }

    public Map<Long, WarehouseDTO> getWarehouseDTOByIdMap() {
        if (warehouseDTOByIdMap == null || warehouseDTOByIdMap.size() != warehouseDTOMap.size()) {
            warehouseDTOByIdMap = indexWarehousesById(warehouseDTOMap.values());
        }
        return warehouseDTOByIdMap;
    }

    public void setWarehouseLocationDTOMap(
            Map<String, WarehouseLocationDTO> warehouseLocationDTOMap
    ) {
        this.warehouseLocationDTOMap = warehouseLocationDTOMap == null
                ? new HashMap<>()
                : warehouseLocationDTOMap;
        this.warehouseLocationDTOByIdMap =
                indexLocationsById(this.warehouseLocationDTOMap.values());
    }

    public Map<Long, WarehouseLocationDTO> getWarehouseLocationDTOByIdMap() {
        if (warehouseLocationDTOByIdMap == null
                || warehouseLocationDTOByIdMap.size() != warehouseLocationDTOMap.size()) {
            warehouseLocationDTOByIdMap = indexLocationsById(warehouseLocationDTOMap.values());
        }
        return warehouseLocationDTOByIdMap;
    }

    private Map<Long, WarehouseDTO> indexWarehousesById(Collection<WarehouseDTO> warehouses) {
        Map<Long, WarehouseDTO> result = new HashMap<>();
        warehouses.stream()
                .filter(Objects::nonNull)
                .filter(warehouse -> warehouse.getId() != null)
                .forEach(warehouse -> result.put(warehouse.getId(), warehouse));
        return result;
    }

    private Map<Long, WarehouseLocationDTO> indexLocationsById(
            Collection<WarehouseLocationDTO> locations
    ) {
        Map<Long, WarehouseLocationDTO> result = new HashMap<>();
        locations.stream()
                .filter(Objects::nonNull)
                .filter(location -> location.getId() != null)
                .forEach(location -> result.put(location.getId(), location));
        return result;
    }

}
