package com.xdp.inv.dto.search;

import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransactionSearch extends XDPSearch {

    Long invHeaderId;

    @Builder.Default
    String refType = "#";

    @Builder.Default
    Long itemId = -1L;

    @Builder.Default
    Long lotId = -1L;

}
