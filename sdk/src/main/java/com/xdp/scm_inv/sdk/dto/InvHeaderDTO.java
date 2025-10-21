package com.xdp.scm_inv.sdk.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;

import java.util.Date;
import java.util.List;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
// Phieu nhap/xuat/transfer/adjust kho
public class InvHeaderDTO {

    Long id;

    String application;

    String refType;

    String refCode;

    // Ma giao dich
    String code;

    // Nha may
    Long siteId;

    // Ma loai giao dich lay tu MD Transaction Type
    String transCode;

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

    // Ngay hoa don
    @Temporal(TemporalType.TIMESTAMP)
    @JsonFormat(shape = JsonFormat.Shape.STRING, pattern = "yyyy-MM-dd'T'HH:mm:ssZ", timezone = "Asia/Ho_Chi_Minh")
    Date invoiceDate;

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
    Integer status = 1;

    // Danh sach du lieu giao dich lo
    List<LotTransactionDTO> lotTransactionDTOs;

    public Date getTransDate() {
        if (ObjectUtils.isEmpty(transDate)) {
            transDate = new Date();
        }
        return transDate;
    }

}
