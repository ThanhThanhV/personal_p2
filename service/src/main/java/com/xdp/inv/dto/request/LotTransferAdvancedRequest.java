package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Request DTO cho việc điều chuyển lot nâng cao với validation rules
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotTransferAdvancedRequest {
    
    /**
     * Danh sách các lot nguồn cần điều chuyển
     */
    private List<TransferItem> sourceLots;
    
    /**
     * ID của lot đích (nếu null thì tạo lot mới)
     */
    private Long targetLotId;
    
    /**
     * Giá đơn vị mới cho lot đích
     */
    private Double newUnitCost;
    
    /**
     * Quy tắc validation
     */
    private LotValidationRules validationRules;
    
    /**
     * Ghi chú cho thao tác điều chuyển
     */
    private String note;
    
    /**
     * Có cập nhật giá của lot nguồn không
     */
    private Boolean updateSourcePrice;
    
    /**
     * Giá đơn vị mới cho lot nguồn (nếu updateSourcePrice = true)
     */
    private Double newSourcePrice;
}

