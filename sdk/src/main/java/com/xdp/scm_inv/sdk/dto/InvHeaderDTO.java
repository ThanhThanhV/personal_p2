package com.xdp.scm_inv.sdk.dto;

// import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
@JsonIgnoreProperties(ignoreUnknown = true)
// Phieu nhap/xuat/transfer/adjust kho
public class InvHeaderDTO extends XDPBaseDTO {

    Long id;

    Long checkId;

    String application;

    String refType;

    String refCode;

    String relatedRef;

    // Ma giao dich
    String code;

    // Nha may
    Long siteId;

    // Den nha may (Cho dieu chuyen)
    Long toSiteId;

    // Loai giao dich lay tu MD transactionType lay truong Code
    String transCode;

    // Loai giao dich lay tu MD transactionType lay truong Type
    String transType;

    String transaction;

    // Loai: IN/OUT/TRANSFER
    String type;

    // Ky hach toan
    String period;

    // Ngay giao dich
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant transDate;

    // Loai tien te
    String currency;

    // Ty gia
    Double exchangeRate;

    // Loai ty gia
    String exchangeType;

    // Ngay hieu luc ty gia
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant exchangeEffectDate;

    // So hoa don
    String invoiceNo;

    // So chung tu
    String documentNo;

    // Ngay chung tu
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant documentDate;

    // Tong gia von hang hoa
    Double totalAmount;

    // Ngay het han giao dich
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    Instant expiredDate;

    String description;

    @Builder.Default
    boolean syncAuto = true;

    // Nguoi phu trach
    String responsibleId;

    // Co the huy chung tu
    @Builder.Default
    @JsonProperty("isCancelable")
    boolean isCancelable = false;

    // Da huy chung tu
    Boolean canceled;

    Map<String, Object> data;

    @Builder.Default
    Map<String, Object> workflowConfig = new HashMap<>();

    // Danh sach du lieu giao dich
    List<InvTransactionDTO> transactions;

    // Danh sach du lieu giao dich lo
    List<LotTransactionDTO> lotTransactionDTOs;

    public Instant getTransDate() {
        return ObjectUtils.isEmpty(transDate)
                ? Instant.now()
                : transDate;
    }

    public void buildConfigWorkflow() {
        if (workflowConfig == null) {
            workflowConfig = new HashMap<>();
        }
        workflowConfig.put("refApp", "scm-inv-service");
        workflowConfig.put("refEntity", "inv_header");
        workflowConfig.put("refType", resolveWorkflowRootType());
        workflowConfig.put("refId", getId());
    }

    private String resolveWorkflowRootType() {
        String transactionType = transaction;
        if (Objects.isNull(transactionType) && Objects.nonNull(transType)) {
            transactionType = transType;
        }
        if (Objects.isNull(transactionType)) {
            return null;
        }
        if (transactionType.equalsIgnoreCase("GR")) {
            return "GR";
        }
        if (transactionType.equalsIgnoreCase("GI")) {
            return "GI";
        }
        if (transactionType.equalsIgnoreCase("TRN") || transactionType.equalsIgnoreCase("TRANSFER") || transactionType.equalsIgnoreCase("INV_TRN")) {
            return "TRN";
        }
        if (transactionType.equalsIgnoreCase("ADJ") || transactionType.equalsIgnoreCase("ADJ-IN") || transactionType.equalsIgnoreCase("ADJ-OUT")) {
            return "ADJ";
        }
        return transactionType;
    }

    public InvHeaderDTO(Long id, String code, String type, String refCode, String refType, String application,
                        Long siteId, Long toSiteId, String transCode, String transType, Instant transDate, String transaction, String period,
                        String currency, Double exchangeRate, String exchangeType, Instant exchangeEffectDate, String invoiceNo,
                        String documentNo, Instant documentDate, Double totalAmount, Instant expiredDate, String description,
                        Map<String, Object> data,
                        Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                        String updateBy, Long version, Integer status, boolean isCancelable
    ) {
        this.id = id;
        this.code = code;
        this.type = type;
        this.refCode = refCode;
        this.refType = refType;
        this.application = application;
        this.siteId = siteId;
        this.toSiteId = toSiteId;
        this.transCode = transCode;
        this.transType = transType;
        this.transDate = transDate;
        this.transaction = transaction;
        this.period = period;
        this.currency = currency;
        this.exchangeRate = exchangeRate;
        this.exchangeType = exchangeType;
        this.exchangeEffectDate = exchangeEffectDate;
        this.invoiceNo = invoiceNo;
        this.documentNo = documentNo;
        this.documentDate = documentDate;
        this.totalAmount = totalAmount;
        this.expiredDate = expiredDate;
        this.description = description;
        this.data = data;
        this.isCancelable = isCancelable;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}
