package com.xdp.inv.integration.dto;

// import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.xdp.scm_inv.sdk.dto.XDPBaseDTO;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;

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

    private Long id;

    private Long transactionTypeId;

    private Long documentTypeId;

    private Long exchangeRateId;

    private Long currencyId;

    private Double exchangeRate;

    private String exchangeType;

    private String description;

    private String documentNumber;

    private String documentNumberRoot;

    private String referenceDocument;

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

    private Long sobId;

    private Long periodId;

    private Integer transactionStage;

    private Long editFromId;

    private Long sequence;

    private Long salePersonId;

    private Integer postingType;

    private Integer funcType;

    private Long funcId;

    private Long invoiceFormatId;

    private String approvedBy;

    private Instant approvedDate;

    private Long moduleId;

    private Long fiscalYearId;

    private Integer paymentMethod;

    private Long printFormatId;

    private String printFormatNumber;

    private Long taxId;

    private Boolean taxCal;

    private String invoiceFormat;

    private String invoiceSign;

    private String invoiceNumber;

    private Long partnerIssueId;

    private Integer taxCategory;

    private String namePartner;

    private String address;

    private Integer cancelStatus;

    private Long cancelFromId;

    private String cancelFromDocNumber;

    private String application;

    private List<GlTransDetailsDTO> items;

}
