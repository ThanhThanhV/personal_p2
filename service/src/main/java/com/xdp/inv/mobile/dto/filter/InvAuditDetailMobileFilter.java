package com.xdp.inv.mobile.dto.filter;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.SuperBuilder;

@Setter
@Getter
@NoArgsConstructor
@AllArgsConstructor
@SuperBuilder
public class InvAuditDetailMobileFilter {

    @Builder.Default
    @Schema(description = "Mã số lô hàng")
    String lotCode = "#";

    public String getLotCode() {
        if (lotCode == null || lotCode.isEmpty()) {
            return "#";
        }
        return lotCode.toUpperCase();
    }
}
