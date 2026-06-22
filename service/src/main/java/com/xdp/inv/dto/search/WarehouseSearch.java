package com.xdp.inv.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;

@EqualsAndHashCode(callSuper = true)
@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
@FieldDefaults(level = AccessLevel.PRIVATE)
public class WarehouseSearch extends BasicSearch {

    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Nhà máy ids")
    Set<Long> siteIds;

    public Set<Long> resolveSiteIds() {
        Set<Long> result = new HashSet<>();

        if (ObjectUtils.isNotEmpty(siteIds)) {
            result.addAll(siteIds);
        }

        if (ObjectUtils.isNotEmpty(siteId)) {
            result.add(siteId);
        }

        return result;
    }

    public String buildKey(Long cid) {
        String typeString = (ObjectUtils.isEmpty(getTypes()))
                ? "ALL"
                : getTypes().stream().map(String::valueOf).collect(Collectors.joining(","));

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
