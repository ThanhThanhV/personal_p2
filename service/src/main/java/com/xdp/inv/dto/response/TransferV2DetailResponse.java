package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Chi tiết phiếu TRANSFER gồm đầu phiếu và các giao dịch nguồn/đích")
public class TransferV2DetailResponse {

    @Schema(description = "Thông tin đầu phiếu có transaction=TRANSFER")
    InvHeaderDTO header;

    @Schema(description = "Danh sách giao dịch; mỗi dòng có storage nguồn, storage đích, hạch toán và các cặp lot")
    List<InvTransactionDTO> transactions;
}
