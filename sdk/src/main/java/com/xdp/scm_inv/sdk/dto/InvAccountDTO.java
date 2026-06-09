package com.xdp.scm_inv.sdk.dto;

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
    private Long id;
    private Long transactionId;
    private String accounting;
    private Long coaId;
    private String type;
    private Double amount;
    private Long itemId;
    private String itemCode;
    private String itemName;
    private Long sobId;
    private Map<Long, Long> elements;
    private Long secondaryCostElementId;
}
