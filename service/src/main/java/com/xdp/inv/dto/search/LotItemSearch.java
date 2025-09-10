package com.xdp.inv.dto.search;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class LotItemSearch {
    Long itemId;
    Long warehouseId;
}
