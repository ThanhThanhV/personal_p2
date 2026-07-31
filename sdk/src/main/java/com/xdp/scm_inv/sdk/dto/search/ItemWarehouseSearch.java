package com.xdp.scm_inv.sdk.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Set;

@EqualsAndHashCode(callSuper = true)
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class ItemWarehouseSearch extends BasicSearch {

    @Builder.Default
    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode = DEFAULT_STRING;

    @Builder.Default
    @Schema(description = "Nhà máy codes")
    Set<String> siteCodes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Kho codes")
    Set<String> warehouseCodes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Location codes")
    Set<String> locationCodes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Vật tư/hàng hóa codes")
    Set<String> itemCodes = DEFAULT_STRING_SET;

    @Builder.Default
    @Schema(description = "Vật tư/hàng hóa IDs")
    Set<Long> itemIds = Set.of();

    public void setItemCode(String itemCode) {
        this.itemCode = ObjectUtils.isEmpty(itemCode) ? BasicSearch.DEFAULT_STRING : itemCode;
    }

    public void setSiteCodes(Set<String> siteCodes) {
        this.siteCodes = ObjectUtils.isEmpty(siteCodes) ? BasicSearch.DEFAULT_STRING_SET : siteCodes;
    }

    public void setWarehouseCodes(Set<String> warehouseCodes) {
        this.warehouseCodes = ObjectUtils.isEmpty(warehouseCodes) ? BasicSearch.DEFAULT_STRING_SET : warehouseCodes;
    }

    public void setLocationCodes(Set<String> locationCodes) {
        this.locationCodes = ObjectUtils.isEmpty(locationCodes) ? BasicSearch.DEFAULT_STRING_SET : locationCodes;
    }

    public void setItemCodes(Set<String> itemCodes) {
        this.itemCodes = ObjectUtils.isEmpty(itemCodes) ? BasicSearch.DEFAULT_STRING_SET : itemCodes;
    }

}
