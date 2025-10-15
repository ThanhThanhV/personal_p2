package com.xdp.inv.dto.search;

import lombok.*;
import lombok.experimental.SuperBuilder;

import java.util.Set;

@EqualsAndHashCode(callSuper = true)
@Data
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class WareHouseSearch extends BasicSearch {

    @Builder.Default
    private Set<String> types = Set.of("#");

    private Long siteId;

}
