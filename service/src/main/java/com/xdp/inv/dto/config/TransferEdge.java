package com.xdp.inv.dto.config;

import com.xdp.inv.dto.PeriodicCostTransaction;
import lombok.*;

import java.math.BigDecimal;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TransferEdge {

    /**
     * Item được điều chuyển
     */
    private String itemCode;

    /**
     * Số lượng điều chuyển
     */
    private BigDecimal quantity;

    /**
     * Bucket nguồn
     */
    private String sourceKey;

    /**
     * Bucket đích
     */
    private String targetKey;

    /**
     * Dùng để createBalance nếu bucket nguồn chưa tồn tại
     */
    private PeriodicCostTransaction sourceNode;

    /**
     * Dùng để createBalance nếu bucket đích chưa tồn tại
     */
    private PeriodicCostTransaction targetNode;
}