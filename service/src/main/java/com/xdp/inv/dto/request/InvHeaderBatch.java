package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import com.xdp.inv.dto.response.ItemTransactionResponse;
import com.xdp.inv.model.InvHeader;
import com.xdp.scm_inv.sdk.dto.InvHeaderDTO;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import lombok.*;
import lombok.experimental.FieldDefaults;
import org.apache.commons.lang3.ObjectUtils;

import java.io.Serializable;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Setter
@Getter
@AllArgsConstructor
@NoArgsConstructor
@Builder
@FieldDefaults(level = lombok.AccessLevel.PRIVATE)
public class InvHeaderBatch implements Serializable {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    @Schema(description = "Mã loại giao dịch")
    String transCode;

    // Loai: IN/OUT/TRANSFER
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    // Ky hach toan
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    String period;

    // Nha may
    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    // Ngay giao dich
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày giao dịch")
    Instant transDate;

    // Loai tien te
    @Schema(description = "Loại tiền tệ (VND, USD...)")
    String currency;

    // Ty gia
    @Schema(description = "Tỷ giá hối đoái")
    BigDecimal exchangeRate;

    // Ngay hieu luc ty gia
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày hiệu lực tỷ giá")
    Instant exchangeEffectDate;

    // So hoa don
    @Schema(description = "Số hóa đơn")
    String invoiceNo;

    // So chung tu
    @Schema(description = "Số chứng từ")
    String documentNo;

    // Ngay chung tu
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày chứng từ")
    Instant documentDate;

    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Schema(description = "Goods")
    List<InvTransactionDTO> goods;

    public InvHeaderDTO toDTO() {
        return InvHeaderDTO.builder()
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
                .pricingMethod(response.getItemPricingMethod())
                .siteId(response.getSiteId())
                .siteCode(response.getSiteCode())
                .warehouseId(response.getWarehouseId())
                .warehouseCode(response.getWarehouseCode())
                .quantity(response.getQuantity())
                .locationId(response.getLocationId())
                .locationCode(response.getLocationCode())
                .lotId(response.getLotId())
                .locationType(response.getLocationType())
                .sobId(response.getSobId())
                .coaId(response.getCoaId())
                .debit(response.getDebit())
                .credit(response.getCredit())
                .unit(response.getUnit())
                .unitCost(response.getUnitCost())
                .totalAmount(response.getTotalAmount())
                .costVarianceAmount(response.getCostVarianceAmount())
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
