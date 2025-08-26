package com.xdp.inv.dto.search;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LotSearch {
    @Builder.Default
    private String code = "#";
    @Builder.Default
    private String itemCode = "#";
    @Builder.Default
    private Integer status = -1;
    private Date fromExpired;
    private Date toExpired;

    public Integer getStatus() {
        if (status == null) {
            return -1;
        }
        return status;
    }


    public String getCode() {
        if (code == null || code.isEmpty()) {
            return "#";
        }
        return code.toUpperCase();
    }


    public String getItemCode() {
        if (itemCode == null || itemCode.isEmpty()) {
            return "#";
        }
        return itemCode.toUpperCase();
    }


}
