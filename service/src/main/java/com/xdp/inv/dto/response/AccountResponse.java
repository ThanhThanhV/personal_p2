package com.xdp.inv.dto.response;


import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "Dòng hạch toán kho kèm thông tin hàng hóa")
public class AccountResponse {

    @Schema(description = "ID bản ghi")
    private Long id;

    @Schema(description = "ID dòng giao dịch kho")
    private Long transactionId;

    @Schema(description = "ID dòng giao dịch kho")
    private Long invTransactionId;

    @Schema(description = "ID dòng giao dịch lô")
    private Long lotTransactionId;

    @Schema(description = "Tài khoản hạch toán")
    private String accounting;

    @Schema(description = "ID hệ thống tài khoản")
    private Long coaId;

    @Schema(description = "Loại nghiệp vụ")
    private String type;

    @Schema(description = "Loại tham chiếu nghiệp vụ")
    private String refType;

    @Schema(description = "Số tiền hạch toán")
    private BigDecimal amount;

    @Schema(description = "ID hàng hóa trong MD")
    private Long itemId;

    @Schema(description = "Tên hàng hóa lấy từ MD")
    private String itemName;

    @Schema(description = "Mã hàng hóa lấy từ MD")
    private String itemCode;

    @Schema(description = "ID sổ kế toán")
    private Long sobId;

    @Schema(description = "Phân đoạn hạch toán")
    private String segmentId;

    @Schema(description = "ID yếu tố chi phí thứ cấp")
    private Long secondaryCostElementId;

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public AccountResponse(
            Long id, Long invTransactionId, String accounting, String type, BigDecimal amount, Long itemId,
            Long sobId) {
        this.id = id;
        this.invTransactionId = invTransactionId;
        this.accounting = accounting;
        this.type = type;
        this.amount = amount;
        this.itemId = itemId;
        this.sobId = sobId;
    }

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public AccountResponse(
            Long id, Long invTransactionId, String accounting, String type, BigDecimal amount, Long itemId,
            Long sobId, String segmentId) {
        this.id = id;
        this.invTransactionId = invTransactionId;
        this.accounting = accounting;
        this.type = type;
        this.amount = amount;
        this.itemId = itemId;
        this.sobId = sobId;
        this.segmentId = segmentId;
    }

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public AccountResponse(
            Long id, Long lotTransactionId, String accounting, String type, BigDecimal amount, Long itemId,
            String segmentId) {
        this.id = id;
        this.lotTransactionId = lotTransactionId;
        this.accounting = accounting;
        this.type = type;
        this.amount = amount;
        this.itemId = itemId;
        this.segmentId = segmentId;
    }

    /** Dữ liệu nghiệp vụ từ query; mã/tên danh mục được bổ sung theo batch từ MD. */
    public AccountResponse(
            Long id, Long invTransactionId, String accounting, String type, String refType, BigDecimal amount,
            Long itemId, Long sobId) {
        this.id = id;
        this.invTransactionId = invTransactionId;
        this.accounting = accounting;
        this.type = type;
        this.refType = refType;
        this.amount = amount;
        this.itemId = itemId;
        this.sobId = sobId;
    }

}
