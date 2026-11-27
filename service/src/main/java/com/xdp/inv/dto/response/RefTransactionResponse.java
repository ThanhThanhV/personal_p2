package com.xdp.inv.dto.response;

import com.xdp.md.sdk.dto.ItemDTO;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.md.sdk.dto.WarehouseDTO;
import com.xdp.md.sdk.dto.WarehouseLocationDTO;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.xdp.inv.service.LotAssignmentPolicyService.ReceiptCatalogs;
import com.xdp.inv.service.PackagingResolverService.Snapshot;
import com.xdp.inv.service.StockLimitService.Check;
import com.xdp.inv.utils.ValidateUtils.ItemStorageDuplicates;
import com.xdp.md.sdk.dto.TransactionTypeDTO;
import com.xdp.md.sdk.dto.UnitInfo;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_po.sdk.dto.GrTransactionDTO;
import com.xdp.scm_inv.sdk.dto.erp.CheckPeriodDTO;
import com.xdp.scm_inv.sdk.dto.erp.PeriodDTO;
import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(hidden = true, description = "Ngữ cảnh nội bộ của một lần xử lý: dữ liệu tham chiếu nạp batch và kết quả RAM. "
        + "Không phải response API và không công bố các map/khóa kiểm trùng cho client.")
// Thong tin du lieu chung
public class RefTransactionResponse {

    /**
     * Snapshot khóa dòng của riêng request. Nạp dòng DB còn giữ trước khi kiểm payload;
     * tạo lại theo từng đầu phiếu import, không dùng state trên business bean singleton.
     */
    @JsonIgnore
    @Schema(hidden = true)
    @Builder.Default
    ItemStorageDuplicates itemStorageDuplicates = new ItemStorageDuplicates();

    @JsonIgnore
    @Schema(hidden = true)
    Check stockLimitCheck;

    @JsonIgnore
    @Builder.Default
    Snapshot packagingSnapshot = Snapshot.empty();

    @Schema(description = "Is công ty")
    boolean isCompany;

    @Schema(description = "Unit thông tin")
    UnitInfo unitInfo;

    @Builder.Default
    Map<Long, List<InfoMessageDTO>> infoMessages = new HashMap<>();

    @Builder.Default
    Map<String, ItemDTO> itemDTOMap = new HashMap<>();

    @Builder.Default
    Map<Long, ItemDTO> itemDTOByIdMap = new HashMap<>();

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
    Map<Long, SiteDTO> siteDTOByIdMap = new HashMap<>();

    @Builder.Default
    Map<String, ItemSiteDTO> itemSiteDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, ItemWarehouseDTO> itemWarehouseDTOMap = new HashMap<>();

    @Builder.Default
    Map<Long, InvTransactionDTO> invTransactionDTOMap = new HashMap<>();

    @Builder.Default
    Map<Long, LotTransactionDTO> lotTransactionDTOMap = new HashMap<>();

    /**
     * Snapshot lượng lô đã được các phiếu khác yêu cầu, chỉ dùng trong một lần lưu TRANSFER.
     */
    @Builder.Default
    Map<Long, BigDecimal> transferPendingQuantityByLot = new HashMap<>();

    @Builder.Default
    Map<String, LotMasterDTO> lotMasterDTOMap = new HashMap<>();

    @Builder.Default
    Map<Long, LotMasterDTO> lotMasterDTOByIdMap = new HashMap<>();

    @Builder.Default
    Map<String, TransactionTypeDTO> transactionTypeDTOMap = new HashMap<>();

    // Du lieu map cua Base
    @Builder.Default
    Map<String, BaseTransactionDTO> baseTransactionDTOMap = new HashMap<>();

    @Builder.Default
    Map<Long, GrTransactionDTO> grPoSources = new HashMap<>();

    // Du lieu map cua Ky ngan sach
    @Builder.Default
    Map<String, PeriodDTO> periodDTOMap = new HashMap<>();

    @Builder.Default
    Map<String, CheckPeriodDTO> checkPeriodDTOMap = new HashMap<>();

    /**
     * Snapshot tai khoan cap la ACTIVE, load mot lan cho ca request/batch.
     */
    Set<String> postableAccountCodes;

    /**
     * Snapshot catalog/binding của cả request GR, nạp trước vòng xử lý dòng.
     */
    @JsonIgnore
    @Schema(hidden = true)
    @Builder.Default
    ReceiptCatalogs receiptCatalogs = ReceiptCatalogs.empty();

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

    public void setItemDTOMap(Map<String, ItemDTO> itemDTOMap) {
        this.itemDTOMap = itemDTOMap == null ? new HashMap<>() : itemDTOMap;
        this.itemDTOByIdMap = indexById(this.itemDTOMap.values(), ItemDTO::getId);
    }

    public Map<Long, ItemDTO> getItemDTOByIdMap() {
        if (itemDTOByIdMap == null || itemDTOByIdMap.isEmpty()) {
            itemDTOByIdMap = indexById(itemDTOMap.values(), ItemDTO::getId);
        }
        return itemDTOByIdMap;
    }

    public void setSiteDTOMap(Map<String, SiteDTO> siteDTOMap) {
        this.siteDTOMap = siteDTOMap == null ? new HashMap<>() : siteDTOMap;
        this.siteDTOByIdMap = indexById(this.siteDTOMap.values(), SiteDTO::getId);
    }

    public Map<Long, SiteDTO> getSiteDTOByIdMap() {
        if (siteDTOByIdMap == null || siteDTOByIdMap.isEmpty()) {
            siteDTOByIdMap = indexById(siteDTOMap.values(), SiteDTO::getId);
        }
        return siteDTOByIdMap;
    }

    public void setLotMasterDTOMap(Map<String, LotMasterDTO> lotMasterDTOMap) {
        this.lotMasterDTOMap = lotMasterDTOMap == null ? new HashMap<>() : lotMasterDTOMap;
        this.lotMasterDTOByIdMap = indexById(this.lotMasterDTOMap.values(), LotMasterDTO::getId);
    }

    public Map<Long, LotMasterDTO> getLotMasterDTOByIdMap() {
        lotMasterDTOByIdMap = indexById(lotMasterDTOMap.values(), LotMasterDTO::getId);
        return lotMasterDTOByIdMap;
    }

    public Map<Long, WarehouseDTO> getWarehouseDTOByIdMap() {
        if (warehouseDTOByIdMap == null || warehouseDTOByIdMap.isEmpty()) {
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
        if (warehouseLocationDTOByIdMap == null || warehouseLocationDTOByIdMap.isEmpty()) {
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

    private <T> Map<Long, T> indexById(
            Collection<T> values,
            java.util.function.Function<T, Long> idExtractor
    ) {
        Map<Long, T> result = new HashMap<>();
        values.stream().filter(Objects::nonNull).forEach(value -> {
            Long id = idExtractor.apply(value);
            if (id != null) {
                result.put(id, value);
            }
        });
        return result;
    }

}
