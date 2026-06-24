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
public class VendorAccountDTO extends XDPBaseDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "ID công ty / Tenant ID")
    Long companyId;

    @Schema(description = "ID nhà cung cấp")
    Long vendorId;

    @Schema(description = "Bank mã")
    String bankCode;

    @Schema(description = "Bank branch tên")
    String bankBranchName;

    @Schema(description = "Bank no")
    String bankNo;

    @Schema(description = "Iban number")
    String ibanNumber;

    @Schema(description = "Tài khoản holder")
    String accountHolder;

}
