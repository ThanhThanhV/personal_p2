package com.xdp.scm_inv.sdk.dto.erp;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class TaxDTO extends XDPBaseDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "ID công ty / Tenant ID")
    Long companyId;

    @Schema(description = "Thuế mã")
    String taxCode;

    @Schema(description = "Thuế tên")
    String taxName;

    @Schema(description = "Tỷ lệ/tỷ giá")
    BigDecimal rate;

    @Schema(description = "Thuế loại")
    Integer taxType;

    // Khong chiu thue
    @Schema(description = "Not taxable")
    Boolean notTaxable;

}
