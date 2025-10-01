package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.inv.utils.ApplicationConstants;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.List;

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

    // Ma giao dich
    private String code;

    // Ma loai giao dich lay tu MD Transaction Type
    private String transCode;

    // Loai: IN/OUT/TRANSFER
    private String type;

    // Ky hach toan
    private String period;

    // Ngay giao dich
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date transDate;

    // Loai tien te
    private String currency;

    // Ty gia
    private Double exchangeRate;

    // Ngay hieu luc ty gia
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date exchangeEffectDate;

    // So hoa don
    private String invoiceNo;

    // Ngay hoa don
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date invoiceDate;

    // So chung tu
    private String documentNo;

    // Ngay chung tu
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    private Date documentDate;

    // Tong gia von hang hoa
    private Double totalAmount;

    // Ngay het han giao dich
    private Date expiredDate;

    private String description;

    // Danh sach du lieu giao dich
    List<InvTransactionRequest> transactionRequests;

    // Danh sach du lieu giao dich lo
    List<LotTransactionDTO> lotTransactionDTOs;

    @Builder.Default
    private Integer status = ApplicationConstants.STATUS_NEW;

    public Date getTransDate() {
        if (transDate == null) {
            transDate = new Date();
        }
        return transDate;
    }

}
