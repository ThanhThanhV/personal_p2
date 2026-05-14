package com.xdp.scm_inv.sdk.dto.search;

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
    String keyword = "#";

    @Builder.Default
    String code = "#";

    @Builder.Default
    String lotCode = "#";

    @Builder.Default
    String itemCode = "#";

    @Builder.Default
    Integer status = -1;

    Instant fromExpired;

    Instant toExpired;

    @Builder.Default
    Long siteId = -1L;

    @Builder.Default
    Long warehouseId = -1L;

    @Builder.Default
    Long locationId = -1L;

    @Builder.Default
    Long itemId = -1L;

    @Builder.Default
    Set<String> lotCodes = Set.of("#");

    @Builder.Default
    Set<Long> lotIds = Set.of(-1L);

    @Builder.Default
    Set<Long> siteIds = Set.of(-1L);

    @Builder.Default
    Set<Long> warehouseIds = Set.of(-1L);

    @Builder.Default
    Set<Long> itemIds = Set.of(-1L);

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
