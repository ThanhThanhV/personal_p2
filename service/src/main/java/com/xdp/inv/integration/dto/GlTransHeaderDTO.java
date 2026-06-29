package com.xdp.inv.integration.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@EqualsAndHashCode(callSuper = true)
@Data
@SuperBuilder
@AllArgsConstructor
@NoArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class GlTransHeaderDTO extends XDPBaseDTO {

    Long id;

    Long transactionTypeId;

    Long documentTypeId;

    Long exchangeRateId;

    Long currencyId;

    BigDecimal exchangeRate;

    String exchangeType;

    String description;

    String documentNumber;

    String documentNumberRoot;

    String referenceDocument;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant docDate;

    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant postingDate;

    Long sobId;

    Long periodId;

    Integer transactionStage;

    Long editFromId;

    Long sequence;

    Long salePersonId;

    Integer postingType;

    Integer funcType;

    Long funcId;

    Long invoiceFormatId;

    String approvedBy;

    Instant approvedDate;

    Long moduleId;

    Long fiscalYearId;

    Integer paymentMethod;

    Long printFormatId;

    String printFormatNumber;

    Long taxId;

    Boolean taxCal;

    String invoiceFormat;

    String invoiceSign;

    String invoiceNumber;

    Long partnerIssueId;

    Integer taxCategory;

    String namePartner;

    String address;

    Integer cancelStatus;

    Long cancelFromId;

    String cancelFromDocNumber;

    String application;

    List<GlTransDetailsDTO> items;

}
