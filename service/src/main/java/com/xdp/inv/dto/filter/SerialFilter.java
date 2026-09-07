package com.xdp.inv.dto.filter;

import com.xdp.scm_inv.sdk.utils.StringUtils;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import lombok.experimental.SuperBuilder;

import java.util.List;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Payload tìm kiếm Tác vụ Vận hành WMS")
public class SerialFilter {

    private String keyword;

    private String state;

    private Long headerId;

    private List<Long> transactionIds;

    public String getKeyword() {
        return StringUtils.isNotEmpty(keyword) ? keyword.trim() : "#";
    }

    public Long getHeaderId() {
        return headerId != null ? headerId : -1L;
    }

    public List<Long> getTransactionIds() {
        return transactionIds != null && !transactionIds.isEmpty()
                ? transactionIds
                : List.of(-1L);
    }

    public String getState() {
        return StringUtils.isNotEmpty(state) ? state.trim() : "#";
    }


}
