package com.xdp.inv.dto.request;

// import com.fasterxml.jackson.annotation.JsonFormat;
import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;
import com.xdp.scm_inv.sdk.dto.LotTransactionDTO;
import jakarta.persistence.Temporal;
import jakarta.persistence.TemporalType;
import lombok.*;
import lombok.experimental.FieldDefaults;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

@Setter
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonIgnoreProperties(ignoreUnknown = true)
@FieldDefaults(level = AccessLevel.PRIVATE)
public class InvHeaderRequest {

    @Schema(description = "Mã định danh (ID)")
    Long id;

    @Schema(description = "Ứng dụng nguồn")
    String application;

    @Schema(description = "Loại tham chiếu")
    String refType;

    @Schema(description = "Mã tham chiếu")
    String refCode;

    // Ma giao dich
    @Schema(description = "Mã đối tượng / Mã giao dịch")
    String code;

    // Ma loai giao dich lay tu MD Transaction Type
    @Schema(description = "Mã loại giao dịch")
    String transCode;

    // Loai: IN/OUT/TRANSFER
    @Schema(description = "Phân loại (IN/OUT/TRANSFER...)")
    String type;

    // Ky hach toan
    @Schema(description = "Kỳ kế toán / Kỳ hạch toán (yyyyMM)")
    String period;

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

    // Ngay hoa don
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Invoice ngày")
    Instant invoiceDate;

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

    // Tong gia von hang hoa
    @Schema(description = "Tổng giá trị / Tổng số tiền")
    BigDecimal totalAmount;

    // Ngay het han giao dich
    /*@JsonFormat(
            shape = JsonFormat.Shape.STRING,
            pattern = "yyyy-MM-dd'T'HH:mm:ssZ",
            timezone = "Asia/Ho_Chi_Minh"
    )*/
    @Schema(description = "Ngày hết hạn giao dịch")
    Instant expiredDate;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    // Danh sach du lieu giao dich
    @Schema(description = "Transaction requests")
    List<InvTransactionRequest> transactionRequests;

    // Danh sach du lieu giao dich lo
    @Schema(description = "Danh sách giao dịch lô chi tiết")
    List<LotTransactionDTO> lotTransactionDTOs;

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    Integer status = ApplicationConstants.STATUS_NEW;

    public Instant getTransDate() {
        if (transDate == null) {
            transDate = Instant.now();
        }
        return transDate;
    }

}
