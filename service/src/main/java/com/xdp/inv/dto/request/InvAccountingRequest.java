package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.lib.dto.RequestContext;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvAccountingRequest {
    @Schema(description = "Mã định danh (ID)")
    private Long id;
    @Schema(description = "ID vật tư/hàng hóa transaction")
    private Long itemTransactionId;
    @Schema(description = "Accounting")
    private String accounting;
    @Schema(description = "ID segment")
    private String segmentId;
    //debit, credit
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    private String type;
    //bản tệ
    @Schema(description = "bản tệ")
    private BigDecimal amount;
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    private String period;
    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;

    @JsonIgnore
    public String getHash(RequestContext context) {
        return context.getCompanyId() + "#" + getItemTransactionId() + "#" + getType() + "#" + getAccounting() + "#" + getSegmentId();
    }

}
