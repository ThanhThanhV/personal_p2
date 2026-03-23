package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Date;
import java.util.List;
import java.util.Map;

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
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    Date transDate;

    // Loai tien te
    String currency;

    // Ty gia
    Double exchangeRate;

    // Loai ty gia
    String exchangeType;

    // Ngay hieu luc ty gia
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    Date exchangeEffectDate;

    // So hoa don
    String invoiceNo;

    // So chung tu
    String documentNo;

    // Ngay chung tu
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    Date documentDate;

    // Tong gia von hang hoa
    Double totalAmount;

    // Ngay het han giao dich
    Date expiredDate;

    String description;

    @Builder.Default
    boolean syncAuto = true;

    // Nguoi phu trach
    String responsibleId;

    Long processInstanceId;

    String state;

    // Co the huy chung tu
    boolean isCancelable;

    // Da huy chung tu
    Boolean canceled;

    Map<String, Object> data;

    // Danh sach du lieu giao dich
    List<InvTransactionDTO> transactions;

    // Danh sach du lieu giao dich lo
    List<LotTransactionDTO> lotTransactionDTOs;

    public Date getTransDate() {
        if (ObjectUtils.isEmpty(transDate)) {
            transDate = new Date();
        }
        return transDate;
    }

    public InvHeaderDTO(Long id, String code, String type, String refCode, String refType, String application,
                        Long siteId, Long toSiteId, String transCode, String transType, Date transDate, String transaction, String period,
                        String currency, Double exchangeRate, String exchangeType, Date exchangeEffectDate, String invoiceNo,
                        String documentNo, Date documentDate, Double totalAmount, Date expiredDate, String description,
                        Long processInstanceId, String state, Map<String, Object> data,
                        Long companyId, Date createDate, String createBy, Date modifiedDate,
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
        this.processInstanceId = processInstanceId;
        this.state = state;
        this.data = data;
        this.isCancelable = isCancelable;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}
