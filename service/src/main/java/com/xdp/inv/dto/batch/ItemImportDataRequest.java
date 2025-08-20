package com.xdp.inv.dto.batch;

import com.fasterxml.jackson.annotation.JsonIgnore;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

/**
 * DTO cho import data của Item
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ItemImportDataRequest {
    private Long id;
    private String code;
    private String name;
    private String description;
    private String unit;
    private String sku;
    private Long goodsTypeId;
    @JsonIgnore
    private String goodsTypeCode;
    private Long goodsGroupId;
    @JsonIgnore
    private String goodsGroupCode;
    private Long goodsPropertyId;
    private Long goodsOriginId;
    @JsonIgnore
    private String goodsOriginCode;
    private String pricingMethod;
    private Integer leadTime;
    private Long safetyStock;
    private Integer shelfLife;
    private Integer minOnHand;
    private Integer maxOnHand;
    private Map<String, Object> attributes;
}
