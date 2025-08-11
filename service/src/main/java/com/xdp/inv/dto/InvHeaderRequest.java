package com.xdp.inv.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.inv.utils.ApplicationConstants;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
public class InvHeaderRequest {
    private Long id;
    private String application;
    private String refType;
    private String refCode;
    private Date transDate;
    private String transCode;
    private String currency;
    private Double exchangeRate;
    private Date currencyEffectDate;
    private String invoiceNo;
    private Date invoiceDate;
    private Double totalAmount;
    private Long fromSite;
    private Long fromWarehouse;
    private Long toSite;
    private Long toWarehouse;
    private String description;
    
    @Builder.Default
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;
}
