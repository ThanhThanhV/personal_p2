package com.xdp.inv.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import com.xdp.inv.utils.ApplicationConstants;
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
    //Mã giao dịch 
    private String code;
    //Mã loại giao dịch lấy từ MD transaction type
    private String transCode;
    //in/out/transfer
    private String type;
    //kỳ hoạch toán
    private String period;
    //ngày giao dịch
    private Date transDate;
    //loại tiền tệ
    private String currency;
    //tỉ giá
    private Double exchangeRate;

    private Date exchangeEffectDate;
    //số hóa đơn
    private String invoiceNo;
    //ngày hóa đơn
    private Date invoiceDate;
    //số chứng từ
    private String documentNo;
    private Double totalAmount;
    private String description;

    // Danh sach du lieu giao dich
    List<InvTransactionRequest> transactionRequests;

    // Danh sach du lieu giao dich lo
    List<LotTransactionDTO> lotTransactionDTOs;

    @Builder.Default
    private Integer status = ApplicationConstants.ENTITY_ACTIVE;
    //Ngày hết hạn đơn hàng
    private Date expiredDate;

    public Date getTransDate() {
        if (transDate == null) {
            transDate = new Date();
        }
        return transDate;
    }
}
