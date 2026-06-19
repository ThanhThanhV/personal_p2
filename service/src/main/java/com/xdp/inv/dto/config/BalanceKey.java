package com.xdp.inv.dto.config;

import lombok.*;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Getter
@Setter
public class BalanceKey {
    Long itemId;
    Long siteId;
    Long warehouseId;
    Long lotId;
}
