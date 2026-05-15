package com.xdp.inv.dto.request;


// import com.fasterxml.jackson.annotation.JsonFormat;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;

import java.io.Serializable;
import java.util.ArrayList;
import java.time.Instant;
import java.util.List;
import java.util.Map;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvHeaderBatch implements Serializable {

    Long id;

    String code;

    String transCode;

    // Loai: IN/OUT/TRANSFER
    String type;

    // Ky hach toan
    String period;

    // Nha may
    Long siteId;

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

    Double totalAmount;

    String description;

    List<InvTransactionDTO> goods;

    public InvHeaderDTO toDTO() {
        return InvHeaderDTO.builder()
                .id(id)
                .code(code)
                .transCode(transCode)
                .type(type)
                .period(period)
                .siteId(siteId)
                .transDate(transDate)
                .currency(currency)
                .exchangeRate(exchangeRate)
                .exchangeEffectDate(exchangeEffectDate)
                .invoiceNo(invoiceNo)
                .documentNo(documentNo)
                .documentDate(documentDate)
                .totalAmount(totalAmount)
                .description(description)
                .build();
    }

    public static List<InvHeaderBatch> of(List<InvHeaderDTO> headerDTOs, Map<Long, List<ItemTransactionResponse>> items) {
        if (ObjectUtils.isEmpty(headerDTOs)) {
            return List.of();
        }
        List<InvHeaderBatch> results = new ArrayList<>();
        headerDTOs.forEach(headerDTO -> {
            InvHeaderBatch headerBatch = InvHeaderBatch.of(headerDTO);
            if (items.containsKey(headerDTO.getId())) {
                headerBatch.setGoods(InvHeaderBatch.of(items.get(headerDTO.getId())));
            }
            results.add(headerBatch);
        });
        return results;
    }

    public static InvTransactionDTO of(ItemTransactionResponse response) {
        return InvTransactionDTO.builder()
                .id(response.getId())
                .refId(response.getRefId())
                .refCode(response.getRefCode())
                .refHeaderCode(response.getRefHeaderCode())
                .itemId(response.getItemId())
                .itemCode(response.getItemCode())
                .siteId(response.getSiteId())
                .warehouseId(response.getWarehouseId())
                .quantity(response.getQuantity())
                .locationId(response.getLocationId())
                .locationType(response.getLocationType())
                .sobId(response.getSobId())
                .coaId(response.getCoaId())
                .debit(response.getDebit())
                .credit(response.getCredit())
                .unit(response.getUnit())
                .unitCost(response.getUnitCost())
                .totalAmount(response.getTotalAmount())
                .state(response.getState())
                .status(ApplicationConstants.ENTITY_ACTIVE)
                .build();
    }

    public static List<InvTransactionDTO> of(List<ItemTransactionResponse> responses) {
        if (responses == null || responses.isEmpty()) {
            return List.of();
        }
        return responses.stream().map(InvHeaderBatch::of).toList();
    }

    public static InvHeaderBatch of(InvHeader invHeader) {
        return InvHeaderBatch.builder()
                .id(invHeader.getId())
                .code(invHeader.getCode())
                .transCode(invHeader.getTransCode())
                .type(invHeader.getType())
                .siteId(invHeader.getSiteId())
                .period(invHeader.getPeriod())
                .transDate(invHeader.getTransDate())
                .currency(invHeader.getCurrency())
                .exchangeRate(invHeader.getExchangeRate())
                .exchangeEffectDate(invHeader.getExchangeEffectDate())
                .invoiceNo(invHeader.getInvoiceNo())
                .documentNo(invHeader.getDocumentNo())
                .documentDate(invHeader.getDocumentDate())
                .totalAmount(invHeader.getTotalAmount())
                .description(invHeader.getDescription())
                .build();
    }

    public static InvHeaderBatch of(InvHeaderDTO dto) {
        return InvHeaderBatch.builder()
                .id(dto.getId())
                .code(dto.getCode())
                .transCode(dto.getTransCode())
                .type(dto.getType())
                .siteId(dto.getSiteId())
                .period(dto.getPeriod())
                .transDate(dto.getTransDate())
                .currency(dto.getCurrency())
                .exchangeRate(dto.getExchangeRate())
                .exchangeEffectDate(dto.getExchangeEffectDate())
                .invoiceNo(dto.getInvoiceNo())
                .documentNo(dto.getDocumentNo())
                .documentDate(dto.getDocumentDate())
                .totalAmount(dto.getTotalAmount())
                .description(dto.getDescription())
                .build();
    }

}
