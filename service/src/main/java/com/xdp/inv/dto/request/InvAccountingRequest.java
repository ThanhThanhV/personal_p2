package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.dto.RequestContext;
import com.xdp.inv.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvAccountingRequest {
    private Long id;
    private Long itemTransactionId;
    private String accounting;
    private String segmentId;
    //debit, credit
    private String type;
    //bản tệ
    private Double amount;
    private String period;
    @Builder.Default
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;

    @JsonIgnore
    public String getHash(RequestContext context) {
        return context.getCompanyId() + "#" + getItemTransactionId() + "#" + getType() + "#" + getAccounting() + "#" + getSegmentId();
    }

}
