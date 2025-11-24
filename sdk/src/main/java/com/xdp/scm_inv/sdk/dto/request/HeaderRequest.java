package com.xdp.scm_inv.sdk.dto.request;

import com.xdp.scm_inv.sdk.dto.InvAccountingDTO;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.Collections;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class HeaderRequest {

    InvHeaderDTO header;

    @Builder.Default
    List<InvTransactionDTO> invTransactions = Collections.emptyList();

    @Builder.Default
    List<InvAccountingDTO> invAccountings = Collections.emptyList();

    @Builder.Default
    List<LotTransactionDTO> lotTransactions = Collections.emptyList();

}
