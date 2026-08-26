package com.xdp.inv.wms.operation.dto;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.time.Instant;

@Data
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
public class WmsInvTransactionSerialResponse extends XDPBaseDTO {

    private Long id;

    private String serialCode;

    private String invHeaderCode;

    private String transaction;

    private Instant transDate;

    private Long itemId;

    private String itemCode;

    private Long lotId;

    private String lotCode;

    private Long siteId;

    private String siteCode;

    private Long warehouseId;

    private String warehouseCode;

    private Long locationId;

    // transfer only

    private Long toSiteId;

    private String toSiteCode;

    private Long toWarehouseId;

    private String toWarehouseCode;

    private Long toLocationId;

    private Long toLotId;

    private String toLotCode;
}
