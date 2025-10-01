package com.xdp.inv.dto.request;


import com.fasterxml.jackson.annotation.JsonFormat;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvHeader;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.apache.commons.lang3.ObjectUtils;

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

    private Double totalAmount;

    private String description;

    List<InvTransactionRequest> goods;

    public InvHeaderRequest toHeaderRequest() {
        return InvHeaderRequest.builder()
                .id(id)
                .code(code)
                .transCode(transCode)
                .type(type)
                .period(period)
                .transDate(transDate)
                .currency(currency)
                .exchangeRate(exchangeRate)
                .exchangeEffectDate(exchangeEffectDate)
                .invoiceNo(invoiceNo)
                .invoiceDate(invoiceDate)
                .documentNo(documentNo)
                .documentDate(documentDate)
                .totalAmount(totalAmount)
                .description(description).build();
    }

    public static List<InvHeaderBatch> of(List<InvHeader> headers, Map<Long, List<ItemTransactionResponse>> items) {
        if (ObjectUtils.isEmpty(headers)) {
            return List.of();
        }
        List<InvHeaderBatch> results = new ArrayList<>();
        headers.forEach(header -> {
            InvHeaderBatch headerBatch = InvHeaderBatch.of(header);
            if (items.containsKey(header.getId())) {
                headerBatch.setGoods(InvTransactionRequest.of(items.get(header.getId())));
            }
            results.add(headerBatch);
        });
        return results;
    }


    public static InvHeaderBatch of(InvHeader invHeader) {
        return InvHeaderBatch.builder()
                .id(invHeader.getId())
                .code(invHeader.getCode())
                .transCode(invHeader.getTransCode())
                .type(invHeader.getType())
                .period(invHeader.getPeriod())
                .transDate(invHeader.getTransDate())
                .currency(invHeader.getCurrency())
                .exchangeRate(invHeader.getExchangeRate())
                .exchangeEffectDate(invHeader.getExchangeEffectDate())
                .invoiceNo(invHeader.getInvoiceNo())
                .invoiceDate(invHeader.getInvoiceDate())
                .documentNo(invHeader.getDocumentNo())
                .documentDate(invHeader.getDocumentDate())
                .totalAmount(invHeader.getTotalAmount())
                .description(invHeader.getDescription())
                .build();
    }


}
