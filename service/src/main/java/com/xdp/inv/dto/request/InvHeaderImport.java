package com.xdp.inv.dto.request;


import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.Date;
import java.util.List;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class InvHeaderImport implements Serializable {
    private Long id;
    private String code;
    private String transType;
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

    List<ItemTransactionRequest> goods;

    public InvHeaderRequest toHeaderRequest() {
        return InvHeaderRequest.builder().id(id).code(code).transType(transType).type(type).
                period(period).transDate(transDate).currency(currency).exchangeRate(exchangeRate).
                exchangeEffectDate(exchangeEffectDate).invoiceNo(invoiceNo).invoiceDate(invoiceDate).documentNo(documentNo).
                totalAmount(totalAmount).description(description).build();
    }

}
