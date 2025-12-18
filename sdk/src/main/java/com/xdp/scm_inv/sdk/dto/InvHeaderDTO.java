package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.lib.dto.RequestContext;
import com.xdp.lib.utils.SnowflakeId;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Date;
import java.util.List;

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

    boolean syncAuto;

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

    public void initData(RequestContext context, InvHeaderDTO dto) {
        String transType = dto.getTransType().toUpperCase();
        String transaction =
                (transType.equals(ApplicationConstants.TransactionType.ADJ_IN.getValue()) ||
                        transType.equals(ApplicationConstants.TransactionType.ADJ_OUT.getValue()))
                        ? transType
                        : transType.split(ApplicationConstants.Symbol.HYPHEN.getValue())[0];

        this.setId(SnowflakeId.getInstance().nextId());
        this.setTransaction(transaction);
        this.setCompanyId(context.getCompanyId());
        this.setCreateBy(context.getRequester());
        this.setUpdateBy(context.getRequester());
        this.setCreateDate(context.getRequestTime());
        this.setModifiedDate(context.getRequestTime());
        this.setStatus(ApplicationConstants.STATUS_NEW);
    }

    public InvHeaderDTO(Long id, String code, String type, Long siteId, Long toSiteId,
                        String transCode, String transType, Date transDate, String transaction, String period,
                        String currency, Double exchangeRate, Date exchangeEffectDate, String invoiceNo,
                        String documentNo, Date documentDate, Double totalAmount, Date expiredDate, String description,
                        Long companyId, Date createDate, String createBy, Date modifiedDate,
                        String updateBy, Long version, Integer status
    ) {
        this.id = id;
        this.code = code;
        this.type = type;
        this.siteId = siteId;
        this.toSiteId = toSiteId;
        this.transCode = transCode;
        this.transType = transType;
        this.transDate = transDate;
        this.transaction = transaction;
        this.period = period;
        this.currency = currency;
        this.exchangeRate = exchangeRate;
        this.exchangeEffectDate = exchangeEffectDate;
        this.invoiceNo = invoiceNo;
        this.documentNo = documentNo;
        this.documentDate = documentDate;
        this.totalAmount = totalAmount;
        this.expiredDate = expiredDate;
        this.description = description;
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

}
