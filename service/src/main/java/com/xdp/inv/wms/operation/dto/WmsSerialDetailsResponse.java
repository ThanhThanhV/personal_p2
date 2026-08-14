package com.xdp.inv.wms.operation.dto;

import com.xdp.inv.wms.operation.model.WmsInvTransactionSerial;
import com.xdp.inv.wms.operation.model.WmsSerialInventory;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.util.List;

@Data
@SuperBuilder
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
@AllArgsConstructor
public class WmsSerialDetailsResponse extends XDPBaseDTO {
    // convert DTO TODO
    WmsSerialInventory inventory;
    List<WmsInvTransactionSerialResponse> transactionSerials;
}
