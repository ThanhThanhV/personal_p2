package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.List;

/**
 * Request DTO cho việc điều chỉnh lot
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotTransferRequest {
    
    private Long target;

    private List<TransferItem> sources;

    private String priceMethod;
}
