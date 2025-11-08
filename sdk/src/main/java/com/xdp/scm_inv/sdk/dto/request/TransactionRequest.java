package com.xdp.scm_inv.sdk.dto.request;

import com.xdp.scm_inv.sdk.dto.BaseTransactionDTO;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;

import java.util.List;
import java.util.Set;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class TransactionRequest<H> {

    boolean showError;

    boolean restore;

    @Builder.Default
    Set<Long> deleteIds = Set.of(-1L);

    List<H> transactions;

}
