package com.xdp.scm_inv.sdk.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotSearch extends BasicSearch {

    @Builder.Default
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code = DEFAULT_STRING;

    @Schema(description = "From expired")
    Instant fromExpired;

    @Schema(description = "To expired")
    Instant toExpired;

    @Builder.Default
    Set<String> lotCodes = DEFAULT_STRING_SET;

    @Builder.Default
    Set<String> siteCodes = DEFAULT_STRING_SET;

    @Builder.Default
    Set<String> itemCodes = DEFAULT_STRING_SET;

    @Builder.Default
    Set<String> locationCodes = DEFAULT_STRING_SET;

    @Builder.Default
    Set<String> refHeaderCodes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Danh sách ID vật tư / hàng hóa")
    Set<Long> itemIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "Danh sách ID nhà máy / chi nhánh")
    Set<Long> siteIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "Danh sách ID kho")
    Set<Long> warehouseIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "Danh sách ID vị trí kho")
    Set<Long> locationIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "Danh sách ID lô hàng")
    Set<Long> lotIds = DEFAULT_LONG_SET;

    @Builder.Default
    BigDecimal fromUnitCost = BigDecimal.valueOf(-1);

    @Builder.Default
    BigDecimal toUnitCost = BigDecimal.valueOf(-1);

    // filter mobile
    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status = DEFAULT_INT;

    Long siteId;

    Long warehouseId;

    public String getCode() {
        if (code == null || code.isEmpty()) {
            return DEFAULT_STRING;
        }
        return code.toUpperCase();
    }

    @Override
    public String getItemCode() {
        String value = super.getItemCode();
        return value == null ? DEFAULT_STRING : value.toUpperCase();
    }

    public void setLotCodes(Set<String> lotCodes) {
        this.lotCodes = ObjectUtils.isEmpty(lotCodes) ? DEFAULT_STRING_SET : lotCodes;
    }

    public Set<String> getLotCodes() {
        return ObjectUtils.isEmpty(lotCodes) ? DEFAULT_STRING_SET : lotCodes;
    }

    public void setLocationCodes(Set<String> locationCodes) {
        this.locationCodes = ObjectUtils.isEmpty(locationCodes) ? DEFAULT_STRING_SET : locationCodes;
    }

    public Set<String> getLocationCodes() {
        return ObjectUtils.isEmpty(locationCodes) ? DEFAULT_STRING_SET : locationCodes;
    }

    public void setSiteCodes(Set<String> siteCodes) {
        this.siteCodes = ObjectUtils.isEmpty(siteCodes) ? DEFAULT_STRING_SET : siteCodes;
    }

    public Set<String> getSiteCodes() {
        return ObjectUtils.isEmpty(siteCodes) ? DEFAULT_STRING_SET : siteCodes;
    }

    public void setItemCodes(Set<String> itemCodes) {
        this.itemCodes = ObjectUtils.isEmpty(itemCodes) ? DEFAULT_STRING_SET : itemCodes;
    }

    public Set<String> getItemCodes() {
        return ObjectUtils.isEmpty(itemCodes) ? DEFAULT_STRING_SET : itemCodes;
    }

    public Set<String> getRefHeaderCodes() {
        return ObjectUtils.isEmpty(refHeaderCodes) ? DEFAULT_STRING_SET : refHeaderCodes;
    }

    public void setItemIds(Set<Long> itemIds) {
        this.itemIds = ObjectUtils.isEmpty(itemIds) ? DEFAULT_LONG_SET : itemIds;
    }

    public Set<Long> getItemIds() {
        return ObjectUtils.isEmpty(itemIds) ? DEFAULT_LONG_SET : itemIds;
    }

    public void setSiteIds(Set<Long> siteIds) {
        this.siteIds = ObjectUtils.isEmpty(siteIds) ? DEFAULT_LONG_SET : siteIds;
    }

    public Set<Long> getSiteIds() {
        return ObjectUtils.isEmpty(siteIds) ? DEFAULT_LONG_SET : siteIds;
    }

    public void setWarehouseIds(Set<Long> warehouseIds) {
        this.warehouseIds = ObjectUtils.isEmpty(warehouseIds) ? DEFAULT_LONG_SET : warehouseIds;
    }

    public Set<Long> getWarehouseIds() {
        return ObjectUtils.isEmpty(warehouseIds) ? DEFAULT_LONG_SET : warehouseIds;
    }

    public void setLocationIds(Set<Long> locationIds) {
        this.locationIds = ObjectUtils.isEmpty(locationIds) ? DEFAULT_LONG_SET : locationIds;
    }

    public Set<Long> getLocationIds() {
        return ObjectUtils.isEmpty(locationIds) ? DEFAULT_LONG_SET : locationIds;
    }

    public void setLotIds(Set<Long> lotIds) {
        this.lotIds = ObjectUtils.isEmpty(lotIds) ? DEFAULT_LONG_SET : lotIds;
    }

    public Set<Long> getLotIds() {
        return ObjectUtils.isEmpty(lotIds) ? DEFAULT_LONG_SET : lotIds;
    }

    public BigDecimal getFromUnitCost() {
        return fromUnitCost != null ? fromUnitCost : BigDecimal.valueOf(-1);
    }

    public BigDecimal getToUnitCost() {
        return toUnitCost != null ? toUnitCost : BigDecimal.valueOf(-1);
    }

    @Override
    public Integer getStatus() {
        return status != null ? status : DEFAULT_INT;
    }

    public void setFromUnitCost(BigDecimal fromUnitCost) {
        this.fromUnitCost = fromUnitCost == null ? BigDecimal.valueOf(-1) : fromUnitCost;
    }

    public void setToUnitCost(BigDecimal toUnitCost) {
        this.toUnitCost = toUnitCost == null ? BigDecimal.valueOf(-1) : toUnitCost;
    }

    public void normalize() {
        if (this.siteId != null) {
            this.siteIds = new HashSet<>(getSiteIds());
            this.siteIds.remove(DEFAULT_LONG);
            this.siteIds.add(this.siteId);
        }

        if (this.warehouseId != null) {
            this.warehouseIds = new HashSet<>(getWarehouseIds());
            this.warehouseIds.remove(DEFAULT_LONG);
            this.warehouseIds.add(this.warehouseId);
        }
    }
}
