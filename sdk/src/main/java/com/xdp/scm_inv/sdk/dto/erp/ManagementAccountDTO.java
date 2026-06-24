package com.xdp.scm_inv.sdk.dto.erp;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class ManagementAccountDTO {
    @Schema(description = "Mã định danh (ID)")
    private Long id;
    @Schema(description = "ID công ty / Tenant ID")
    private Long companyId;
    @Schema(description = "ID tài khoản")
    private Long accountId;
    @Schema(description = "Tài khoản mã")
    private String accountCode;
    @Schema(description = "Tài khoản tên")
    private String accountName;
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    private Integer status;
    @Schema(description = "Role")
    private String role;
}
