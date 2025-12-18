package com.xdp.inv.dto.md;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ItemSyncRequest {
    Long id;
    Long companyId;

    Date createDate;
    Date modifiedDate;
    Boolean stock;
    Integer status;
    String createBy;
    String updateBy;
    @Builder.Default
    String pricingMethod = ApplicationConstants.PricingMethod.LIFO.name();
    String code;
    String sku;
    String name;
    String description;
    Long goodsTypeId;
    Long goodsGroupId;
    String unit;
}
