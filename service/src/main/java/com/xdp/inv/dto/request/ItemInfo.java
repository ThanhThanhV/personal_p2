package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@AllArgsConstructor
public class ItemInfo {
    private final String code;
    private final String name;
    private final String unitName;
    private final String goodsGroupName;
    private final String goodsTypeName;
}
