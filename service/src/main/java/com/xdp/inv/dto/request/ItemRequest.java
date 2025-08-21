package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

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
    private Long goodsOriginId;
    private Long goodsGroupId;
    private Long goodsPropertyId;
    private String pricingMethod;


    //Số ngày mua tối thiểu của hàng hoá
    private Integer leadTime;
    //Tồn kho an toàn
    private Long safetyStock;

    private String unit;
    private String sku;

    private Integer shelfLife;
    private Integer minOnHand;
    private Integer maxOnHand;

    @JsonIgnore
    @Builder.Default
    private boolean autoCode = true;

    @JsonIgnore
    @Builder.Default
    private boolean forceUpdate = true;

    private Map<String, Object> attributes;
    @Builder.Default
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;

    public String getCode() {
        if (this.code != null) {
            return this.code.toUpperCase();
        }
        return null;
    }
}