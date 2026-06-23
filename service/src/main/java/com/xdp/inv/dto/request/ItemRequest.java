package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.io.Serializable;
import java.util.List;
import java.util.Set;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemRequest implements Serializable {

    Set<Long> ids;

    Set<String> codes;

    Long headerId;

    Long id;
    String code;
    String name;
    String description;

    Long goodsTypeId;
    Long goodsOriginId;
    Long goodsGroupId;
    String goodsGroupCode;
    Long goodsPropertyId;
    String pricingMethod;

    String itemType;

    // Hang hoa luu kho (Mac dinh la False)
    @Builder.Default
    Boolean stock = false;

    // So ngay mua toi thieu cua Hang hoa
    Integer leadTime;

    // Ton kho an toan
    Long safetyStock;

    String unit;
    String sku;

    Integer shelfLife;
    Integer minOnHand;
    Integer maxOnHand;

    // Tai khoan ke toan
    String accountId;

    // Tai khoan doanh thu
    String revenueAccount;

    // Tai khoan ke toan
    String cogsAccount;

    Double standardCost;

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

    List<ItemAttributeRequest> attributes;

    @Builder.Default
    Integer status = ApplicationConstants.ENTITY_ACTIVE;

    List<ItemExchangeRequest> exchanges;

    public String getCode() {
        if (this.code != null) {
            return this.code.toUpperCase();
        }
        return null;
    }

}