package com.xdp.inv.dto.config;

import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class TransferNode {

    private Long itemId;

    private Long siteId;

    private Long warehouseId;

    private Long lotId;
}
