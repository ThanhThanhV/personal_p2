package com.xdp.scm_inv.sdk.dto.search;

// import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonAlias;
import com.fasterxml.jackson.annotation.JsonProperty;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.time.Instant;
import java.util.Set;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PROTECTED)
public class BasicSearch {

    // ===== Default constants =====
    @Schema(description = "String")
    static final String DEFAULT_STRING = "#";

    @Schema(description = "Long")
    static final Long DEFAULT_LONG = -1L;

    @Schema(description = "Int")
    static final Integer DEFAULT_INT = -1;

    static final Set<String> DEFAULT_STRING_SET = Set.of(DEFAULT_STRING);

    static final Set<Long> DEFAULT_LONG_SET = Set.of(DEFAULT_LONG);

    // Tìm kiếm theo mã giao dịch, mã hóa đơn , số chứng từ
    @Builder.Default
    @Schema(description = "Keyword")
    String keyword = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "Mảng từ khóa / mã hàng hóa (tự động loại bỏ giá trị sentinel '#', null hoặc rỗng nếu bị trộn lẫn)")
    @JsonProperty("keyWord")
    @JsonAlias({"keywords", "codes", "itemCodes"})
    Set<String> keyWord = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status = DEFAULT_INT;

    @Builder.Default
    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "ID lô hàng")
    Long lotId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "Mã lô hàng")
    String lotCode = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "Mảng từ khóa / mã (tự động loại bỏ giá trị sentinel '#', null hoặc rỗng nếu bị trộn lẫn)")
    @JsonProperty("codes")
    @JsonAlias({"codes"})
    Set<String> codes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Mã kho")
    String warehouseCode = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "ID kho")
    Long warehouseId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "Mã vị trí kho")
    String locationCode = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "ID vị trí kho")
    Long locationId = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "Mã định danh (ID)")
    Long id = DEFAULT_LONG;

    @Builder.Default
    @Schema(description = "Mã nghiệp vụ giao dịch")
    String transaction = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "Đơn vị tính giao dịch")
    String unit = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "Units")
    Set<String> units = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Mảng IDs hàng hóa (tự động loại bỏ giá trị sentinel -1L, null hoặc <= 0 nếu bị trộn lẫn)")
    Set<Long> ids = DEFAULT_LONG_SET;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "From ngày")
    Instant fromDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "To ngày")
    Instant toDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Start ngày")
    Instant startDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "End ngày")
    Instant endDate;

    @Builder.Default
    @Schema(description = "Vật tư/hàng hóa types")
    Set<String> itemTypes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Ignore vật tư/hàng hóa types")
    Set<String> ignoreItemTypes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Types")
    Set<String> types = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Mã các kho lọc")
    Set<String> warehouseCodes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Tham chiếu codes")
    Set<String> refCodes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Mã các nhà máy/chi nhánh lọc")
    Set<String> siteCodes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Mã các vật tư/hàng hóa lọc")
    Set<String> itemCodes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Mã các vị trí kho lọc")
    Set<String> locationCodes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "IDs các vật tư/hàng hóa lọc")
    Set<Long> itemIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "IDs các nhà máy/chi nhánh lọc")
    Set<Long> siteIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "IDs các kho lọc")
    Set<Long> warehouseIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "IDs các vị trí kho lọc")
    Set<Long> locationIds = DEFAULT_LONG_SET;

    @Builder.Default
    @Schema(description = "Is permission")
    Boolean isPermission = false;

    public boolean isPermission() {
        return Boolean.TRUE.equals(isPermission);
    }

    public Set<Long> getIds() {
        return ObjectUtils.isEmpty(ids) ? DEFAULT_LONG_SET : ids;
    }

    public Set<String> getWarehouseCodes() {
        return ObjectUtils.isEmpty(warehouseCodes) ? DEFAULT_STRING_SET : warehouseCodes;
    }

    public Set<String> getItemTypes() {
        return ObjectUtils.isEmpty(itemTypes) ? DEFAULT_STRING_SET : itemTypes;
    }

    public Set<String> getIgnoreItemTypes() {
        return ObjectUtils.isEmpty(ignoreItemTypes) ? DEFAULT_STRING_SET : ignoreItemTypes;
    }

    public String getKeyword() {
        if (keyword != null && !keyword.isEmpty()) {
            return keyword.toLowerCase();
        } else {
            return "#";
        }
    }

    public Integer getStatus() {
        if (status == null) {
            return -1;
        }
        return status;
    }

    public void setKeyword(String keyword) {
        this.keyword = ObjectUtils.isEmpty(keyword) ? DEFAULT_STRING : keyword;
    }

    public void setSiteId(Long siteId) {
        this.siteId = ObjectUtils.isEmpty(siteId) ? DEFAULT_LONG : siteId;
    }

    public void setSiteCode(String siteCode) {
        this.siteCode = ObjectUtils.isEmpty(siteCode) ? DEFAULT_STRING : siteCode;
    }

    public void setWarehouseCode(String warehouseCode) {
        this.warehouseCode = ObjectUtils.isEmpty(warehouseCode) ? DEFAULT_STRING : warehouseCode;
    }

    public void setItemId(Long itemId) {
        this.itemId = ObjectUtils.isEmpty(itemId) ? DEFAULT_LONG : itemId;
    }

    public void setItemCode(String itemCode) {
        this.itemCode = ObjectUtils.isEmpty(itemCode) ? DEFAULT_STRING : itemCode;
    }

    public void setLotId(Long lotId) {
        this.lotId = ObjectUtils.isEmpty(lotId) ? DEFAULT_LONG : lotId;
    }

    public void setLotCode(String lotCode) {
        this.lotCode = ObjectUtils.isEmpty(lotCode) ? DEFAULT_STRING : lotCode;
    }

    public void setWarehouseId(Long warehouseId) {
        this.warehouseId = ObjectUtils.isEmpty(warehouseId) ? DEFAULT_LONG : warehouseId;
    }

    public void setLocationCode(String locationCode) {
        this.locationCode = ObjectUtils.isEmpty(locationCode) ? DEFAULT_STRING : locationCode;
    }

    public void setLocationId(Long locationId) {
        this.locationId = ObjectUtils.isEmpty(locationId) ? DEFAULT_LONG : locationId;
    }

    public void setId(Long id) {
        this.id = ObjectUtils.isEmpty(id) ? DEFAULT_INT : id;
    }

    public void setTransaction(String transaction) {
        this.transaction = ObjectUtils.isEmpty(transaction) ? DEFAULT_STRING : transaction;
    }

    public void setUnit(String unit) {
        this.unit = ObjectUtils.isEmpty(unit) ? DEFAULT_STRING : unit;
    }

    public void setUnits(Set<String> units) {
        this.units = ObjectUtils.isEmpty(units) ? DEFAULT_STRING_SET : units;
    }

    public void setStatus(Integer status) {
        this.status = ObjectUtils.isEmpty(status) ? DEFAULT_INT : status;
    }

    public void setTypes(Set<String> types) {
        this.types = ObjectUtils.isEmpty(types) ? DEFAULT_STRING_SET : types;
    }

    public void setRefCodes(Set<String> refCodes) {
        this.refCodes = ObjectUtils.isEmpty(refCodes) ? DEFAULT_STRING_SET : refCodes;
    }

    public void setWarehouseCodes(Set<String> warehouseCodes) {
        this.warehouseCodes = ObjectUtils.isEmpty(warehouseCodes) ? DEFAULT_STRING_SET : warehouseCodes;
    }

    public void setItemTypes(Set<String> itemTypes) {
        this.itemTypes = ObjectUtils.isEmpty(itemTypes) ? DEFAULT_STRING_SET : itemTypes;
    }

    public void setIgnoreItemTypes(Set<String> ignoreItemTypes) {
        this.ignoreItemTypes = ObjectUtils.isEmpty(ignoreItemTypes) ? DEFAULT_STRING_SET : ignoreItemTypes;
    }

    public Set<String> getItemCodes() {
        return ObjectUtils.isEmpty(itemCodes) ? DEFAULT_STRING_SET : itemCodes;
    }

    public Set<String> getSiteCodes() {
        return ObjectUtils.isEmpty(siteCodes) ? DEFAULT_STRING_SET : siteCodes;
    }

    public Set<String> getLocationCodes() {
        return ObjectUtils.isEmpty(locationCodes) ? DEFAULT_STRING_SET : locationCodes;
    }

    public Set<Long> getItemIds() {
        return ObjectUtils.isEmpty(itemIds) ? DEFAULT_LONG_SET : itemIds;
    }

    public Set<Long> getSiteIds() {
        return ObjectUtils.isEmpty(siteIds) ? DEFAULT_LONG_SET : siteIds;
    }

    public Set<Long> getWarehouseIds() {
        return ObjectUtils.isEmpty(warehouseIds) ? DEFAULT_LONG_SET : warehouseIds;
    }

    public Set<Long> getLocationIds() {
        return ObjectUtils.isEmpty(locationIds) ? DEFAULT_LONG_SET : locationIds;
    }

    public void setItemCodes(Set<String> itemCodes) {
        this.itemCodes = ObjectUtils.isEmpty(itemCodes) ? DEFAULT_STRING_SET : itemCodes;
    }

    public void setSiteCodes(Set<String> siteCodes) {
        this.siteCodes = ObjectUtils.isEmpty(siteCodes) ? DEFAULT_STRING_SET : siteCodes;
    }

    public void setLocationCodes(Set<String> locationCodes) {
        this.locationCodes = ObjectUtils.isEmpty(locationCodes) ? DEFAULT_STRING_SET : locationCodes;
    }

    public void setItemIds(Set<Long> itemIds) {
        this.itemIds = ObjectUtils.isEmpty(itemIds) ? DEFAULT_LONG_SET : itemIds;
    }

    public void setSiteIds(Set<Long> siteIds) {
        this.siteIds = ObjectUtils.isEmpty(siteIds) ? DEFAULT_LONG_SET : siteIds;
    }

    public void setWarehouseIds(Set<Long> warehouseIds) {
        this.warehouseIds = ObjectUtils.isEmpty(warehouseIds) ? DEFAULT_LONG_SET : warehouseIds;
    }

    public void setLocationIds(Set<Long> locationIds) {
        this.locationIds = ObjectUtils.isEmpty(locationIds) ? DEFAULT_LONG_SET : locationIds;
    }

    public Set<String> getKeyWord() {
        if (keyWord == null) {
            return DEFAULT_STRING_SET;
        }
        return keyWord;
    }

    public void setKeyWord(Set<String> keyWord) {
        this.keyWord = ObjectUtils.isEmpty(keyWord) ? DEFAULT_STRING_SET : keyWord;
    }

}
