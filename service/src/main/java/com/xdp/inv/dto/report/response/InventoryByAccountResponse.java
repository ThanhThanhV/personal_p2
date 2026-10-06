package com.xdp.inv.dto.report.response;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * @deprecated Legacy report component scheduled for removal.
 */
@Deprecated(forRemoval = true)
@Setter
@Getter
public class InventoryByAccountResponse {

    @Schema(description = "Mã tham chiếu")
    String refCode;
    @Schema(description = "Loại tham chiếu")
    String refType;

    String itemCode; // mã hàng hóa
    String itemName; // tên hàng hóa

    String transactionCode; // mã giao dịch
    String documentNumber; // số chứng từ
    LocalDateTime transDate; // ngày giao dịch

    String lotCode; // mã lô hàng

    String siteCode; // mã nhà máy
    String siteName; // tên nhà máy

    String warehouseCode; // mã kho hàng
    String warehouseName; // tên kho hàng

    String transactionType; // loại giao dịch (nhập, xuất, điều chuyển,...)
    String unitName; // đơn vị tính

    BigDecimal quantity; // số lượng
    BigDecimal unitCost; // đơn giá
    BigDecimal amount; // thành tiền

    String credit; // tài khoản có
    String debit; // tài khoản nợ

    String accountName; // tên tài khoản
    BigDecimal debitAmount = BigDecimal.ZERO; // số tiền ghi nợ
    @Schema(description = "Debit tên")
    String debitName;

    BigDecimal creditAmount = BigDecimal.ZERO; // số tiền ghi có
    @Schema(description = "Credit tên")
    String creditName;

    Boolean canceled; // đã bị hủy hay chưa

}
