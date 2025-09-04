package com.xdp.inv.dto.search;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class InvAuditDetailSearch {
    @Builder.Default
    String keyword = "#";

    @Builder.Default
    String state = "#";
    @Builder.Default
    String lotCode="#";
    @Builder.Default
    String itemCode="#";

    @Builder.Default
    private Integer status = -1;


    public String getLotCode () {
        if (lotCode == null || lotCode.isEmpty()) {
            return "#";
        }
        return lotCode.toUpperCase();
    }

    public String getItemCode () {
        if (itemCode == null || itemCode.isEmpty()) {
            return "#";
        }
        return itemCode.toUpperCase();
    }



    public String getKeyword() {
        if (keyword == null || keyword.isEmpty()) {
            return "#";
        }
        return keyword.toUpperCase();
    }


    public String getState() {
        if (state == null || state.isEmpty()) {
            return "#";
        }
        return state.toUpperCase();
    }

    public Integer getStatus() {
        if (status == null) {
            return -1;
        }
        return status;
    }


}
