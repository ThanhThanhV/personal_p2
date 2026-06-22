package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.Set;

/**
 * Request DTO cho việc merge lot
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotMergeRequest {
    
    @Schema(description = "Source")
    private Set<Long> source;
    @Schema(description = "Target")
    private Long target;
    /**
     * AVG - Tính trung bình giá
     * TARGET - Lấy giá lô đích
     */
    @Schema(description = "Đơn giá phương pháp")
    private String priceMethod;
}
