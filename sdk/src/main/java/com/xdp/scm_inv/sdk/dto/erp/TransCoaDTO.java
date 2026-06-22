package com.xdp.scm_inv.sdk.dto.erp;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@EqualsAndHashCode(callSuper = false)
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class TransCoaDTO extends XDPBaseDTO {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "ID công ty / Tenant ID")
    Long companyId;

    @Schema(description = "ID transaction loại")
    Long transactionTypeId;

    @Schema(description = "ID hệ thống tài khoản (COA)")
    Long coaId;

    @Schema(description = "Get all tài khoản")
    Integer getAllAccount;

    @Builder.Default
    List<AccountRefDTO> items = new ArrayList<>();

    @Schema(description = "ID set of books")
    Long setOfBooksId;

}
