package com.xdp.inv.dto.request;

import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;

import java.util.List;
import java.util.Set;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class LotTransactionRequest {

    Long invHeaderId;

    Set<Long> ids;

    @Builder.Default
    Set<Long> deleteIds = Set.of(-1L);

    List<LotTransactionDTO> transactions;

    boolean showError;

    public Set<Long> getDeleteIds() {
        return ObjectUtils.isEmpty(deleteIds) ? Set.of(-1L) : deleteIds;
    }

}
