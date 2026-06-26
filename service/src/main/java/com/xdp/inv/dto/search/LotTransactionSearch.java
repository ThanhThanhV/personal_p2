package com.xdp.inv.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransactionSearch extends BasicSearch {

    @Schema(description = "ID inv đầu phiếu")
    Long invHeaderId;

    @Builder.Default
    String refType = ApplicationConstants.Symbol.HASHTAG.getValue();

    @Builder.Default
    String itemCode = ApplicationConstants.Symbol.HASHTAG.getValue();

    @Builder.Default
    String lotCode = ApplicationConstants.Symbol.HASHTAG.getValue();

    @Builder.Default
    String warehouseCode = ApplicationConstants.Symbol.HASHTAG.getValue();

    @Builder.Default
    String locationCode = ApplicationConstants.Symbol.HASHTAG.getValue();

}
