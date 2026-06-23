package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.xdp.lib.models.CouchDbEntity;
import com.xdp.scm_inv.sdk.cache.CacheId;
import com.xdp.scm_inv.sdk.cache.CacheIndex;
import com.xdp.scm_inv.sdk.dto.response.ItemSuggestResponse;
import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@EqualsAndHashCode(callSuper = true)
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@Data
// Hang hoa
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemDTO extends XDPBaseDTO implements CacheId<Long>, CouchDbEntity {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @CacheIndex(name = "code", priority = 10)
    String code;

    String sku;

    String name;

    String description;

    // Base unit
    String unit;

    // Item Type lay o trong Category
    String itemType;

    // Loai hang hoa
    Long goodsTypeId;

    // Xuat su
    Long goodsOriginId;

    // Nhom hang hoa
    Long goodsGroupId;
    String goodsGroupCode;

    // Thuoc tinh hang hoa
    Long goodsPropertyId;

    // Phuong thuc tinh gia
    String pricingMethod;

    // Chi phi tieu chuan (Danh cho Phuong phap tinh gia = SC)
    Double standardCost;

    Double lastCost;

    Double averageCost;

    // So ngay mua toi thieu cua hang hoa don vi tinh ngay
    Integer leadTime;

    // Ton kho an toan
    Long safetyStock;

    // Luu kho
    Boolean stock;

    // So ngay hang ton kho
    Integer shelfLife;

    // Muc ton kho nho nhat
    Integer minOnHand;

    // Muc ton kho lon nhat
    Integer maxOnHand;

    // Tai khoan ke toan
    String accountId;

    // Tai khoan doanh thu
    String revenueAccount;

    // Tai khoan ke toan
    String cogsAccount;

    // Trong luong vat tu
    @Schema(name = "grossWeight", description = "Trong luong vat tu")
    Double grossWeight;

    // Don vi tinh cua trong luong
    @Schema(name = "weightUnit", description = "Don vi tinh cua trong luong")
    String weightUnit;

    // Quy cach dong kien
    @Schema(name = "size", description = "Quy cach dong kien")
    String size;

    // Ma vat tu thay the
    @Schema(name = "oldMaterialNumber", description = "Ma vat tu thay the (Lay tu Danh muc Vat tu)")
    String oldMaterialNumber;

    @Schema(name = "vendorId", description = "ID nha cung cap")
    Long vendorId;

    @Schema(name = "orgId", description = "ID to chuc")
    Long orgId;

    Map<String, Double> convertedQuantities;

    List<ItemExchangeDTO> exchanges;

    List<Map<String, Object>> stockUnits;

    public static ItemDTO toDTO(ItemSuggestResponse response) {
        List<Map<String, Object>> stockUnits = StringUtils.parseToList(response.getStockUnits());

        return ItemDTO.builder()
                .id(response.getId())
                .code(response.getCode())
                .name(response.getName())
                .unit(response.getUnit())
                .stockUnits(stockUnits)
                .build();
    }

    // Co cac thong tin o trong danh muc Category: goodsGroupCode, itemType...
    public ItemDTO(Long id, String code, String sku, String name, String description, String unit, Long goodsTypeId,
                   Long goodsOriginId, Long goodsGroupId, String goodsGroupCode, Long goodsPropertyId, String itemType,
                   String pricingMethod, Double standardCost,
                   Integer leadTime, Long safetyStock, Boolean stock, Integer shelfLife,
                   Integer minOnHand, Integer maxOnHand, String accountId, String revenueAccount, String cogsAccount,
                   Long vendorId, Long orgId,
                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                   String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.sku = sku;
        this.name = name;
        this.description = description;
        this.unit = unit;
        this.goodsTypeId = goodsTypeId;
        this.goodsOriginId = goodsOriginId;
        this.goodsGroupId = goodsGroupId;
        this.goodsGroupCode = goodsGroupCode;
        this.goodsPropertyId = goodsPropertyId;
        this.itemType = itemType;
        this.pricingMethod = pricingMethod;
        this.standardCost = standardCost;
        this.leadTime = leadTime;
        this.safetyStock = safetyStock;
        this.stock = stock;
        this.shelfLife = shelfLife;
        this.minOnHand = minOnHand;
        this.maxOnHand = maxOnHand;
        this.accountId = accountId;
        this.cogsAccount = cogsAccount;
        this.revenueAccount = revenueAccount;
        this.vendorId = vendorId;
        this.orgId = orgId;

        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    // Co cac thong tin o trong danh muc Category: goodsGroupCode, itemType...
    // grossWeight, weightUnit, size, oldMaterialNumber
    public ItemDTO(Long id, String code, String sku, String name, String description, String unit, Long goodsTypeId,
                   Long goodsOriginId, Long goodsGroupId, String goodsGroupCode, Long goodsPropertyId, String itemType,
                   String pricingMethod, Double standardCost, Integer leadTime, Long safetyStock, Boolean stock,
                   Integer shelfLife, Integer minOnHand, Integer maxOnHand, String accountId, String revenueAccount,
                   String cogsAccount, Double grossWeight, String weightUnit, String size, String oldMaterialNumber,
                   Long vendorId, Long orgId,
                   Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                   String updateBy, Long version, Integer status) {
        this.id = id;
        this.code = code;
        this.sku = sku;
        this.name = name;
        this.description = description;
        this.unit = unit;
        this.goodsTypeId = goodsTypeId;
        this.goodsOriginId = goodsOriginId;
        this.goodsGroupId = goodsGroupId;
        this.goodsGroupCode = goodsGroupCode;
        this.goodsPropertyId = goodsPropertyId;
        this.itemType = itemType;
        this.pricingMethod = pricingMethod;
        this.standardCost = standardCost;
        this.leadTime = leadTime;
        this.safetyStock = safetyStock;
        this.stock = stock;
        this.shelfLife = shelfLife;
        this.minOnHand = minOnHand;
        this.maxOnHand = maxOnHand;
        this.accountId = accountId;
        this.cogsAccount = cogsAccount;
        this.revenueAccount = revenueAccount;
        //
        this.grossWeight = grossWeight;
        this.weightUnit = weightUnit;
        this.size = size;
        this.oldMaterialNumber = oldMaterialNumber;
        this.vendorId = vendorId;
        this.orgId = orgId;

        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public ItemDTO(Long id, String code, String name, String goodsGroupCode) {
        this.id = id;
        this.code = code;
        this.name = name;
        this.goodsGroupCode = goodsGroupCode;
    }

    @Override
    public String getCouchId() {
        return id != null ? String.valueOf(id) : null;
    }
}