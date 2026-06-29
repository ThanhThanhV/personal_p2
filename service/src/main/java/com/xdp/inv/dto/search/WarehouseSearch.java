package com.xdp.inv.dto.search;

import com.xdp.scm_inv.sdk.dto.search.BasicSearch;
import io.swagger.v3.oas.annotations.media.Schema;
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
    @Deprecated
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "Nhà máy ids")
    @Builder.Default
    @Deprecated
    Set<Long> siteIds = Set.of(-1L);

    @Schema(description = "Nhà máy codes")
    @Builder.Default
    Set<String> siteCodes = Set.of("#");

    @Schema(description = "Chế độ lazy load cây vị trí (chỉ hiển thị kho gốc khi không tìm kiếm)")
    @Builder.Default
    Boolean lazy = false;

    public void setSiteIds(Set<Long> siteIds) {
        this.siteIds = ObjectUtils.isEmpty(siteIds) ? Set.of(-1L) : siteIds;
    }

    public void setSiteCodes(Set<String> siteCodes) {
        this.siteCodes = ObjectUtils.isEmpty(siteCodes) ? Set.of("#") : siteCodes;
    }

    public Set<String> resolveSiteCodes() {
        Set<String> result = new HashSet<>();

        if (ObjectUtils.isNotEmpty(siteCodes) && !siteCodes.contains("#")) {
            result.addAll(siteCodes);
        }

        if (ObjectUtils.isNotEmpty(siteCode)) {
            result.add(siteCode);
        }

        return result;
    }

    @Deprecated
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

    /*public String buildKey(Long cid) {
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
    }*/

}
