package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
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

    @Schema(description = "ID inv đầu phiếu")
    Long invHeaderId;

    @Schema(description = "Ids")
    Set<Long> ids;

    @Builder.Default
    Set<Long> deleteIds = Set.of(-1L);

    @Schema(description = "Danh sách các dòng giao dịch chi tiết")
    List<LotTransactionDTO> transactions;

    @Schema(description = "Show error")
    boolean showError;

    public Set<Long> getDeleteIds() {
        return ObjectUtils.isEmpty(deleteIds) ? Set.of(-1L) : deleteIds;
    }

}
