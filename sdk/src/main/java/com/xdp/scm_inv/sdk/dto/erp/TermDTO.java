package com.xdp.scm_inv.sdk.dto.erp;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class TermDTO extends XDPBaseDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "ID công ty / Tenant ID")
    Long companyId;

    @Schema(description = "Term tên")
    String termName;

    @Schema(description = "Term mã")
    String termCode;

    // 1 - Ngay hoa don | 2 - Ngay dat hang | 3 - Ngay xuat kho | 4 - Ngay nhan hang
    @Schema(description = "Base ngày")
    Integer baseDate;

    @Schema(description = "Term")
    Long term;

    @Schema(description = "ID parent term")
    Long parentTermId;

    @Schema(description = "Payment tỷ lệ/tỷ giá")
    Double paymentRate;

    @Schema(description = "First discount term")
    Long firstDiscountTerm;

    @Schema(description = "First prolong ngày")
    Long firstProlongDate;

    @Schema(description = "First discount tỷ lệ/tỷ giá")
    Double firstDiscountRate;

    @Schema(description = "Second discount term")
    Long secondDiscountTerm;

    @Schema(description = "Second prolong ngày")
    Long secondProlongDate;

    @Schema(description = "Second discount tỷ lệ/tỷ giá")
    Double secondDiscountRate;

    @Schema(description = "Third discount term")
    Long thirdDiscountTerm;

    @Schema(description = "Third prolong ngày")
    Long thirdProlongDate;

    @Schema(description = "Third discount tỷ lệ/tỷ giá")
    Double thirdDiscountRate;

}
