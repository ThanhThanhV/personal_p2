package com.xdp.inv.dto.response;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.Instant;

@Data
@AllArgsConstructor
@NoArgsConstructor
@Schema(description = "Chi tiết lỗi của lần chạy tính giá")
public class PricingRunErrorResponse {

    @Schema(description = "ID bản ghi")
    private Long id;

    @Schema(description = "ID lần chạy tính giá")
    private Long pricingRunId;

    @Schema(description = "ID dòng giao dịch kho")
    private Long transactionId;

    @Schema(description = "Diễn giải dòng giao dịch gặp lỗi")
    private String description;

    @Schema(description = "Mã hàng hóa lấy từ MD")
    private String itemCode;

    @Schema(description = "Thông báo lỗi tính giá")
    private String errorMessage;

    @Schema(description = "Mã chứng từ kho")
    private String transactionCode;

    @Schema(description = "Loại giao dịch kho")
    private String transactionType;

    @Schema(description = "Thời điểm giao dịch")
    private Instant transactionDate;


    @Schema(description = "ID hàng hóa trong MD", hidden = true)
    @JsonIgnore
    private Long itemId;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public PricingRunErrorResponse(
            Long id, Long pricingRunId, Long transactionId, String description, String errorMessage,
            String transactionCode, String transactionType, Instant transactionDate, Long itemId) {
        this.id = id;
        this.pricingRunId = pricingRunId;
        this.transactionId = transactionId;
        this.description = description;
        this.errorMessage = errorMessage;
        this.transactionCode = transactionCode;
        this.transactionType = transactionType;
        this.transactionDate = transactionDate;
        this.itemId = itemId;
    }
}
