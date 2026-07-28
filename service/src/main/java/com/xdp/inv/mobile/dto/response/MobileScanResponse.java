package com.xdp.inv.mobile.dto.response;

import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class MobileScanResponse {

    /**
     * ITEM, LOT, SERIAL...
     */
    private String type;

    /**
     * ItemResponse | LotResponse | SerialResponse
     * hoặc List<?> tương ứng
     */
    private Object data;
}