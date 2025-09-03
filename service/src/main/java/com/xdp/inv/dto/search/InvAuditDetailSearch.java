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
    private Integer status = -1;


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
