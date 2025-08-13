package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemRequest {
    private Long id;
    private String code;
    private String name;
    private String description;

    private Long goodsTypeId;
    private Long goodsKindId;
    private Long goodsOriginId;
    private Long goodsGroupId;
    private Long goodsPropertyId;
    private Long pricingMethodId;

    private Long categoryId;
    private String unit;
    private BigDecimal price;
    private String barcode;
    private String sku;

    private Integer shelfLife;
    private Integer minOnHand;
    private Integer maxOnHand;


    private String brand;
    private String model;
    private String manufacturer;
    private String origin;
    private String specifications;
    private Map<String, Object> attributes;
    @Builder.Default
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;
}