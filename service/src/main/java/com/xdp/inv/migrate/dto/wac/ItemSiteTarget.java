package com.xdp.inv.migrate.dto.wac;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ItemSiteTarget {
    private Long itemId;
    private Long siteId;
}
