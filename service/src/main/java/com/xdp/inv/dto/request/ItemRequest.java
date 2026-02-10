package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;

import java.io.Serializable;
import java.util.List;
import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemRequest implements Serializable {

    private Long headerId;

    private Long id;
    private String code;
    private String name;
    private String description;

    private Long goodsTypeId;
    private Long goodsOriginId;
    private Long goodsGroupId;
    private String goodsGroupCode;
    private Long goodsPropertyId;
    private String pricingMethod;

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

}