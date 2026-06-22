package com.xdp.inv.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class InvAuditDetailSearch {
    @Builder.Default
    @Schema(description = "Keyword")
    String keyword = "#";

    @Builder.Default
    @Schema(description = "Trạng thái xử lý")
    String state = "#";
    @Builder.Default
    @Schema(description = "Mã số lô hàng")
    String lotCode = "#";
    @Builder.Default
    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode = "#";

    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    private Integer status = -1;


    public String getLotCode() {
        if (lotCode == null || lotCode.isEmpty()) {
            return "#";
        }
        return lotCode.toUpperCase();
    }

    public String getItemCode() {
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
