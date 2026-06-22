package com.xdp.scm_inv.sdk.dto.crm;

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
public class VendorDTO extends XDPBaseDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "ID công ty / Tenant ID")
    Long companyId;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Tên vi pri")
    String nameViPri;

    @Schema(description = "Tên en pri")
    String nameEnPri;

    @Schema(description = "Tên vi alt")
    String nameViAlt;

    @Schema(description = "Tên en alt")
    String nameEnAlt;

    @Schema(description = "Thuế mã")
    String taxCode;

    @Schema(description = "Duns mã")
    String dunsCode;

    @Schema(description = "Address1")
    String address1;

    @Schema(description = "Address2")
    String address2;

    @Schema(description = "Postal mã")
    String postalCode;

    @Schema(description = "Business line mã")
    String businessLineCode;

    @Schema(description = "Rating mã")
    String ratingCode;

}
