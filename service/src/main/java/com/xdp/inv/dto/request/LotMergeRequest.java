package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Date;
import java.util.List;
import java.util.Set;

/**
 * Request DTO cho việc merge lot
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotMergeRequest {
    
    private Set<Long> source;
    private Long target;
    /**
     * AVG - Tính trung bình giá
     * TARGET - Lấy giá lô đích
     */
    private String priceMethod;
}
