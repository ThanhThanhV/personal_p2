package com.xdp.inv.dto.search;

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

}
