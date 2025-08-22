package com.xdp.inv.dto.request;


import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvHeader;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Builder
public class InvHeaderBatch implements Serializable {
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

    public static List<InvHeaderBatch> of(List<InvHeader> headers, Map<Long, List<ItemTransactionResponse>> items) {
        if(headers==null ||headers.isEmpty()){
            return List.of();
        }
        List<InvHeaderBatch> results = new ArrayList<>();
        headers.forEach(header -> {
            InvHeaderBatch headerBatch = InvHeaderBatch.of(header);
            if (items.containsKey(header.getId())) {
                headerBatch.setGoods(ItemTransactionRequest.of(items.get(header.getId())));
            }
            results.add(headerBatch);
        });
        return results;
    }


    public static InvHeaderBatch of(InvHeader invHeader) {
        return InvHeaderBatch.builder()
                .id(invHeader.getId())
                .code(invHeader.getCode())
                .transType(invHeader.getTransType())
                .type(invHeader.getType())
                .period(invHeader.getPeriod())
                .transDate(invHeader.getTransDate())
                .currency(invHeader.getCurrency())
                .exchangeRate(invHeader.getExchangeRate())
                .exchangeEffectDate(invHeader.getExchangeEffectDate())
                .invoiceNo(invHeader.getInvoiceNo())
                .invoiceDate(invHeader.getInvoiceDate())
                .documentNo(invHeader.getDocumentNo())
                .totalAmount(invHeader.getTotalAmount())
                .description(invHeader.getDescription())
                .build();
    }


}
