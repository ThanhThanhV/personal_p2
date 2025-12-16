package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemRequest implements Serializable {
    private Long id;
    private String code;
    private String name;
    private String description;

    private Long goodsTypeId;
    private Long goodsOriginId;
    private Long goodsGroupId;
    private String goodsGroupCode;
    private Long goodsPropertyId;
    @Builder.Default
    private String pricingMethod = ApplicationConstants.PricingMethod.FIFO.name();

    private String itemType;

    // Hang hoa luu kho (Mac dinh la False)
    @Builder.Default
    private Boolean stock = false;

    //Số ngày mua tối thiểu của hàng hoá
    private Integer leadTime;
    //Tồn kho an toàn
    private Long safetyStock;

    private String unit;
    private String sku;

    private Integer shelfLife;
    private Integer minOnHand;
    private Integer maxOnHand;

    private String accountId;
    private Double standardCost;

    private Map<String, Object> attributes;
    @Builder.Default
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;

    private List<ItemExchangeRequest> exchanges;

    public String getCode() {
        if (this.code != null) {
            return this.code.toUpperCase();
        }
        return null;
    }

    public String getPricingMethod() {
        if (this.pricingMethod == null) {
            this.pricingMethod = ApplicationConstants.PricingMethod.FIFO.name();
        }
        return this.pricingMethod;
    }
}