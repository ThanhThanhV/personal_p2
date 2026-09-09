package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import io.swagger.v3.oas.annotations.media.Schema;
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
@Schema(name = "SerialDetailsResponse", description = "Chi tiết tồn hiện tại và lịch sử giao dịch của một serial")
public class SerialDetailsResponse extends XDPBaseDTO {

    @Schema(description = "Vị trí tồn hiện tại; null khi serial không còn trong kho")
    SerialInventoryResponse inventory;

    @Schema(description = "Lịch sử giao dịch của serial, mới nhất trước")
    List<InvTransactionSerialResponse> transactionSerials;
}
