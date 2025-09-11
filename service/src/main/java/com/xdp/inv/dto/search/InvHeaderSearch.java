package com.xdp.inv.dto.search;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.Set;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InvHeaderSearch {
    //tìm kiếm theo mã giao dịch, mã hóa đơn , số chứng từ
    @Builder.Default
    private String keyword = "#";

    private String transaction;

    //mã loại giao dịch
    @Builder.Default
    private String transCode = "#";

    //ngày giao dịch
    private Date tranDate;
    //ngày hóa đơn
    private Date invoiceDate;
    //status
    @Builder.Default
    private Integer status = -1;
    private Set<Long> ids;


    public String getTransCode() {
        if (transCode != null && !transCode.isEmpty()) {
            return transCode.toUpperCase();
        } else {
            return "#";
        }
    }

    public String getKeyword() {
        if (keyword != null && !keyword.isEmpty()) {
            return keyword.toLowerCase();
        } else {
            return "#";
        }
    }


}
