package com.xdp.scm_inv.sdk.dto.erp;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.md.sdk.dto.BaseDTO;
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
public class AccountRefDTO extends XDPBaseDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "ID công ty / Tenant ID")
    Long companyId;

    @Schema(description = "ID trans coa")
    Long transCoaId;

    @Schema(description = "Tham chiếu tài khoản id text")
    String refAccountIdText;

    @Schema(description = "ID tham chiếu tài khoản")
    Long refAccountId;

    @Schema(description = "Tài khoản tham chiếu loại")
    Integer accountRefType;

    @Schema(description = "Tài khoản mã")
    String accountCode;

    @Schema(description = "Tài khoản tên")
    String accountName;

}
