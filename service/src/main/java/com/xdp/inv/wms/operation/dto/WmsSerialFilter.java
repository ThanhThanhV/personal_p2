package com.xdp.inv.wms.operation.dto;

import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.SuperBuilder;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Payload tìm kiếm Tác vụ Vận hành WMS")
public class WmsSerialFilter {

    private String keyword;

    private Long transactionId;

    public String getKeyword() {
        return StringUtils.isNotEmpty(keyword) ? keyword.trim() : "#";
    }

    public Long getTransactionId() {
        return transactionId != null ? transactionId : -1L;
    }
}
