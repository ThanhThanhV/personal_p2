package com.xdp.inv.dto.search;

import lombok.*;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Set;
import java.util.stream.Collectors;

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

    public String buildKey(Long cid) {
        String typeString = (ObjectUtils.isEmpty(types))
                ? "ALL"
                : types.stream().map(String::valueOf).collect(Collectors.joining(","));

        return String.format("cid=%s|siteId=%s|id=%s|types=%s|status=%s|keyword=%s",
                cid,
                ObjectUtils.isEmpty(getSiteId()) ? "?" : getSiteId().toString(),
                ObjectUtils.isEmpty(getId()) ? "?" : getId().toString(),
                typeString,
                getStatus(),
                ObjectUtils.isEmpty(getKeyword()) ? "?" : getKeyword().trim().toLowerCase()
        );
    }

}
