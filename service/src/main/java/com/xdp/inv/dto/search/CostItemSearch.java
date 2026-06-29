package com.xdp.inv.dto.search;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.experimental.SuperBuilder;

@Data
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class CostItemSearch {

    @Schema(description = "ID transaction")
    private Long transactionId;
    @Schema(description = "Mã vật tư / hàng hóa")
    private String itemCode;
    //tìm kiếm theo mã giao dịch, mã hóa đơn , số chứng từ
    @Builder.Default
    @Schema(description = "Keyword")
    private String keyword = "#";
    @Builder.Default
    @Schema(description = "Trạng thái hoạt động (1: Hoạt động, 0: Ngừng hoạt động)")
    private Integer status = -1;

    public String getKeyword() {
        if (keyword != null && !keyword.isEmpty()) {
            return keyword.toLowerCase();
        } else {
            return "#";
        }
    }

    public Integer getStatus() {
        if (status == null) {
            return -1;
        }
        return status;
    }
}
