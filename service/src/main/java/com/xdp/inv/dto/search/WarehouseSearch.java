package com.xdp.inv.dto.search;

import lombok.*;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Set;

@EqualsAndHashCode(callSuper = true)
@Data
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class WarehouseSearch extends BasicSearch {

    @Builder.Default
    private Set<String> types = Set.of("#");

    private Long siteId;

    public Set<String> setTypes(Set<String> types) {
        if (ObjectUtils.isEmpty(types)) {
            this.types = Set.of("#");
        }
        return this.types;
    }

}
