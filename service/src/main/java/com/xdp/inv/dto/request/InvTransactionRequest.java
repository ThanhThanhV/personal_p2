package com.xdp.inv.dto.request;

import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.util.List;
import java.util.Set;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvTransactionRequest {

    @Builder.Default
    Set<Long> deleteIds = Set.of(-1L);

    List<InvTransactionDTO> transactions;

    boolean showError;

    public Set<Long> getDeleteIds() {
        return ObjectUtils.isEmpty(deleteIds) ? Set.of(-1L) : deleteIds;
    }

}
