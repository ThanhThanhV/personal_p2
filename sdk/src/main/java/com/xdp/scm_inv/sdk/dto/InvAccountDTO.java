package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Map;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvAccountDTO {
    @Schema(description = "Mã định danh (ID)")
    private Long id;
    @Schema(description = "ID transaction")
    private Long transactionId;
    @Schema(description = "Accounting")
    private String accounting;
    @Schema(description = "ID hệ thống tài khoản (COA)")
    private Long coaId;
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    private String type;
    @Schema(description = "Số tiền/giá trị")
    private Double amount;
    @Schema(description = "ID vật tư / hàng hóa")
    private Long itemId;
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;
    @Schema(description = "Tên vật tư / hàng hóa")
    private String itemName;
    @Schema(description = "ID sổ cái kế toán (SOB)")
    private Long sobId;
    @Schema(description = "Elements")
    private Map<Long, Long> elements;
    @Schema(description = "ID secondary giá vốn element")
    private Long secondaryCostElementId;
}
