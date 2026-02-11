package com.xdp.inv.dto.search;

import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransactionSearch extends BasicSearch {

    Long invHeaderId;

    @Builder.Default
    String refType = ApplicationConstants.Symbol.HASHTAG.getValue();

    @Builder.Default
    Long itemId = -1L;

    @Builder.Default
    String itemCode = ApplicationConstants.Symbol.HASHTAG.getValue();

    @Builder.Default
    Long lotId = -1L;

    @Builder.Default
    String lotCode = ApplicationConstants.Symbol.HASHTAG.getValue();

    @Builder.Default
    Long warehouseId = -1L;

    @Builder.Default
    Long locationId = -1L;

    public void setWarehouseId(Long warehouseId) {
        this.warehouseId = ObjectUtils.isEmpty(warehouseId) ? -1L : warehouseId;
    }

    public void setLocationId(Long locationId) {
        this.locationId = ObjectUtils.isEmpty(locationId) ? -1L : locationId;
    }

}
