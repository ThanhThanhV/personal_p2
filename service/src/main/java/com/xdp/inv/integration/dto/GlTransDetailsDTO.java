package com.xdp.inv.integration.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.util.List;

@EqualsAndHashCode(callSuper = true)
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class GlTransDetailsDTO extends XDPBaseDTO {
    private Long id;
    private Long glTransHeaderId;
    private Long accountId;
    private Integer recordType;
    private BigDecimal transactionAmount;
    private BigDecimal localAmount;
    private String description;
    private Long referenceItemId;
    private Long taxId;
    private Boolean isTax;
    private Long activityCenterId;
    private Long itemId;
    private Long poHeaderId;
    private Long poDetailId;
    private Long doHeaderId;
    private Long doDetailId;
    private Integer srcApp;
    private List<ErpSegments> segments;
    private Long secondaryCostElementId;
}