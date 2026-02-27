package com.xdp.inv.dto.response;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.ItemDTO;
import com.xdp.scm_inv.sdk.dto.LotMasterDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Thong tin du lieu chung
public class BasicInfoResponse {

    @Builder.Default
    Map<Long, ItemDTO> itemMap = new HashMap<>();

    @Builder.Default
    Map<Long, LotMasterDTO> lotMasterMap = new HashMap<>();

    @Builder.Default
    Map<Long, List<InvTransactionDTO>> transactionByHeader = new HashMap<>();

    @Builder.Default
    Map<Long, List<AccountResponse>> accountGroupMap = new HashMap<>();

}
