package com.xdp.inv.dto.report.response;

import lombok.Getter;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.LocalDateTime;

@Setter
@Getter
public class InventoryByAccountResponse {

    String refCode;
    String refType;

    Long itemId; // hàng hóa
    String itemCode; // mã hàng hóa
    String itemName; // tên hàng hóa

    String transactionCode; // mã giao dịch
    String documentNumber; // số chứng từ
    LocalDateTime transDate; // ngày giao dịch

    Long lotId; // lô hàng
    String lotCode; // mã lô hàng

    Long siteId; // nhà máy
    String siteName; // tên nhà máy

    Long warehouseId; // kho hàng
    String warehouseName; // tên kho hàng

    String transactionType; // loại giao dịch (nhập, xuất, điều chuyển,...)
    String unitName; // đơn vị tính

    BigDecimal quantity; // số lượng
    BigDecimal unitCost; // đơn giá
    BigDecimal thanhTien; // thành tiền

    String credit; // tài khoản có
    String debit; // tài khoản nợ

    String accountName; // tên tài khoản
    BigDecimal debitAmount = BigDecimal.ZERO; // số tiền ghi nợ
    String debitName;

    BigDecimal creditAmount = BigDecimal.ZERO; // số tiền ghi có
    String creditName;

    Boolean canceled; // đã bị hủy hay chưa

}
