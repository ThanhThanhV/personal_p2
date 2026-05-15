package com.xdp.scm_inv.sdk.dto.erp;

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

    Long id;

    String code;

    Long companyId;

    Long transactionTypeId;

    Long coaId;

    Integer getAllAccount;

    @Builder.Default
    List<AccountRefDTO> items = new ArrayList<>();

    Long setOfBooksId;

}
