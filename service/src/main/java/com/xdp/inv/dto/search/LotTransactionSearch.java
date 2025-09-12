package com.xdp.inv.dto.search;

import lombok.*;
import lombok.experimental.FieldDefaults;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransactionSearch extends XDPSearch {

    Long invHeaderId;

    Long itemId;

    Long lotId;

}
