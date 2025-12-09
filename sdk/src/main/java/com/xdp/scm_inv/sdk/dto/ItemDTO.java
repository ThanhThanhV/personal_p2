package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.cache.CacheId;
import com.xdp.scm_inv.sdk.cache.CacheIndex;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.Date;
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
public class ItemDTO extends XDPBaseDTO implements CacheId<Long> {

    @CacheIndex(name = "code", priority = 10)
    String code;

    String sku;

    String name;

    String description;

    // Base unit
    String unit;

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

    // Tai khoan hach toan
    String accountId;

    Double averageCost;

    String revenueAccount;
    String cogsAccount;

    Map<String, Object> attributes;

    Map<String, Double> convertedQuantities;

    List<ItemExchangeDTO> exchanges;


    public ItemDTO(Long id, String code, String sku, String name, String description, String unit, Long goodsTypeId,
                   Long goodsOriginId, Long goodsGroupId, Long goodsPropertyId, String pricingMethod, Double standardCost, Double lastCost,Double averageCost,
                   Integer leadTime, Long safetyStock, Boolean stock, Integer shelfLife, Integer minOnHand, Integer maxOnHand, String accountId,String revenueAccount, String cogsAccount,
                   Long companyId, Date createDate, String createBy, Date modifiedDate,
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
        this.goodsPropertyId = goodsPropertyId;
        this.pricingMethod = pricingMethod;
        this.standardCost = standardCost;
        this.lastCost = lastCost;
        this.averageCost=averageCost;
        this.leadTime = leadTime;
        this.safetyStock = safetyStock;
        this.stock = stock;
        this.shelfLife = shelfLife;
        this.minOnHand = minOnHand;
        this.maxOnHand = maxOnHand;
        this.accountId = accountId;
        this.cogsAccount=cogsAccount;
        this.revenueAccount=revenueAccount;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public ItemDTO(Long id, String code, String sku, String name, String description, String unit, Long goodsTypeId,
                   Long goodsOriginId, Long goodsGroupId, String goodsGroupCode, Long goodsPropertyId, String pricingMethod, Double standardCost, Double lastCost,Double averageCost,
                   Integer leadTime, Long safetyStock, Boolean stock, Integer shelfLife, Integer minOnHand, Integer maxOnHand, String accountId,String revenueAccount, String cogsAccount,
                   Long companyId, Date createDate, String createBy, Date modifiedDate,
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
        this.pricingMethod = pricingMethod;
        this.standardCost = standardCost;
        this.lastCost = lastCost;
        this.averageCost=averageCost;
        this.leadTime = leadTime;
        this.safetyStock = safetyStock;
        this.stock = stock;
        this.shelfLife = shelfLife;
        this.minOnHand = minOnHand;
        this.maxOnHand = maxOnHand;
        this.accountId = accountId;
        this.cogsAccount=cogsAccount;
        this.revenueAccount=revenueAccount;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}