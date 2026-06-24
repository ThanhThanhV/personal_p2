package com.xdp.scm_inv.sdk.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Set;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotSearch {

    @Builder.Default
    @Schema(description = "Keyword")
    String keyword = "#";

    @Builder.Default
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code = "#";

    @Builder.Default
    @Schema(description = "Mã số lô hàng")
    String lotCode = "#";

    @Builder.Default
    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode = "#";

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status = -1;

    @Schema(description = "From expired")
    Instant fromExpired;

    @Schema(description = "To expired")
    Instant toExpired;

    @Deprecated
    @Builder.Default
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId = -1L;

    @Builder.Default
    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode = "#";

    @Deprecated
    @Builder.Default
    @Schema(description = "ID kho hàng")
    Long warehouseId = -1L;

    @Builder.Default
    @Schema(description = "Mã kho hàng")
    String warehouseCode = "#";

    @Deprecated
    @Builder.Default
    @Schema(description = "ID vị trí kho (Zone/Rack/Row)")
    Long locationId = -1L;

    @Builder.Default
    @Schema(description = "Mã vị trí kho (Zone/Rack/Row)")
    String locationCode = "#";

    @Deprecated
    @Builder.Default
    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId = -1L;

    @Builder.Default
    Set<String> lotCodes = Set.of("#");

    @Deprecated
    @Builder.Default
    Set<Long> lotIds = Set.of(-1L);

    @Deprecated
    @Builder.Default
    Set<Long> siteIds = Set.of(-1L);

    @Builder.Default
    Set<String> siteCodes = Set.of("#");

    @Deprecated
    @Builder.Default
    Set<Long> warehouseIds = Set.of(-1L);

    @Builder.Default
    Set<String> warehouseCodes = Set.of("#");

    @Deprecated
    @Builder.Default
    Set<Long> itemIds = Set.of(-1L);

    @Builder.Default
    Set<String> itemCodes = Set.of("#");

    @Deprecated
    @Builder.Default
    Set<Long> locationIds = Set.of(-1L);

    @Builder.Default
    Set<String> locationCodes = Set.of("#");

    @Builder.Default
    Set<String> refHeaderCodes = Set.of("#");

    @Builder.Default
    BigDecimal fromUnitCost = BigDecimal.valueOf(-1);

    @Builder.Default
    BigDecimal toUnitCost = BigDecimal.valueOf(-1);


    public Long getSiteId() {
        if (siteId == null) {
            return -1L;
        }
        return siteId;
    }

    public Long getWarehouseId() {
        if (warehouseId == null) {
            return -1L;
        }
        return warehouseId;
    }

    public Integer getStatus() {
        if (status == null) {
            return -1;
        }
        return status;
    }

    public String getCode() {
        if (code == null || code.isEmpty()) {
            return "#";
        }
        return code.toUpperCase();
    }

    public String getItemCode() {
        if (itemCode == null || itemCode.isEmpty()) {
            return "#";
        }
        return itemCode.toUpperCase();
    }

    public void setKeyword(String keyword) {
        this.keyword = ObjectUtils.isEmpty(keyword) ? "#" : keyword;
    }

    public void setLotCode(String lotCode) {
        this.lotCode = ObjectUtils.isEmpty(lotCode) ? "#" : lotCode;
    }

    public void setItemCode(String itemCode) {
        this.itemCode = ObjectUtils.isEmpty(itemCode) ? "#" : itemCode;
    }

    public void setSiteId(Long siteId) {
        this.siteId = ObjectUtils.isEmpty(siteId) ? -1L : siteId;
    }

    public void setWarehouseId(Long warehouseId) {
        this.warehouseId = ObjectUtils.isEmpty(warehouseId) ? -1L : warehouseId;
    }

    public void setLocationId(Long locationId) {
        this.locationId = ObjectUtils.isEmpty(locationId) ? -1L : locationId;
    }

    public void setItemId(Long itemId) {
        this.itemId = ObjectUtils.isEmpty(itemId) ? -1L : itemId;
    }

    public void setLotCodes(Set<String> lotCodes) {
        this.lotCodes = ObjectUtils.isEmpty(lotCodes) ? Set.of("#") : lotCodes;
    }

    public void setLotIds(Set<Long> lotIds) {
        this.lotIds = ObjectUtils.isEmpty(lotIds) ? Set.of(-1L) : lotIds;
    }

    public void setSiteIds(Set<Long> siteIds) {
        this.siteIds = ObjectUtils.isEmpty(siteIds) ? Set.of(-1L) : siteIds;
    }

    public void setWarehouseIds(Set<Long> warehouseIds) {
        this.warehouseIds = ObjectUtils.isEmpty(warehouseIds) ? Set.of(-1L) : warehouseIds;
    }

    public void setItemIds(Set<Long> itemIds) {
        this.itemIds = ObjectUtils.isEmpty(itemIds) ? Set.of(-1L) : itemIds;
    }

    public void setLocationIds(Set<Long> locationIds) {
        this.locationIds = ObjectUtils.isEmpty(locationIds) ? Set.of(-1L) : locationIds;
    }

    public void setLocationCodes(Set<String> locationCodes) {
        this.locationCodes = ObjectUtils.isEmpty(locationCodes) ? Set.of("#") : locationCodes;
    }

    public void setSiteCode(String siteCode) {
        this.siteCode = ObjectUtils.isEmpty(siteCode) ? "#" : siteCode;
    }

    public void setWarehouseCode(String warehouseCode) {
        this.warehouseCode = ObjectUtils.isEmpty(warehouseCode) ? "#" : warehouseCode;
    }

    public void setLocationCode(String locationCode) {
        this.locationCode = ObjectUtils.isEmpty(locationCode) ? "#" : locationCode;
    }

    public void setSiteCodes(Set<String> siteCodes) {
        this.siteCodes = ObjectUtils.isEmpty(siteCodes) ? Set.of("#") : siteCodes;
    }

    public void setWarehouseCodes(Set<String> warehouseCodes) {
        this.warehouseCodes = ObjectUtils.isEmpty(warehouseCodes) ? Set.of("#") : warehouseCodes;
    }

    public void setItemCodes(Set<String> itemCodes) {
        this.itemCodes = ObjectUtils.isEmpty(itemCodes) ? Set.of("#") : itemCodes;
    }

    public void setStatus(Integer status) {
        this.status = ObjectUtils.isEmpty(status) ? -1 : status;
    }

    public void setFromUnitCost(BigDecimal fromUnitCost) {
        this.fromUnitCost = fromUnitCost == null ? BigDecimal.valueOf(-1) : fromUnitCost;
    }

    public void setToUnitCost(BigDecimal toUnitCost) {
        this.toUnitCost = toUnitCost == null ? BigDecimal.valueOf(-1) : toUnitCost;
    }

}
