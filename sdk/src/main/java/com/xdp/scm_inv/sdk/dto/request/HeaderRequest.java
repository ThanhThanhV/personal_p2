package com.xdp.scm_inv.sdk.dto.request;

import com.xdp.scm_inv.sdk.dto.*;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.Collections;
import java.util.List;
import java.util.Set;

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

    @Builder.Default
    List<ItemWarehouseDTO> itemWarehouses = Collections.emptyList();

    @Builder.Default
    Set<Long> refIds = Collections.emptySet();

}
