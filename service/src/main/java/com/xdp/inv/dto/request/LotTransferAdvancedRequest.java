package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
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
    @Schema(description = "Source lots")
    private List<TransferItem> sourceLots;
    
    /**
     * ID của lot đích (nếu null thì tạo lot mới)
     */
    @Schema(description = "ID target lô hàng")
    private Long targetLotId;
    
    /**
     * Giá đơn vị mới cho lot đích
     */
    @Schema(description = "New unit giá vốn")
    private BigDecimal newUnitCost;
    
    /**
     * Quy tắc validation
     */
    @Schema(description = "Validation rules")
    private LotValidationRules validationRules;
    
    /**
     * Ghi chú cho thao tác điều chuyển
     */
    @Schema(description = "Note")
    private String note;
    
    /**
     * Có cập nhật giá của lot nguồn không
     */
    @Schema(description = "Update source đơn giá")
    private Boolean updateSourcePrice;
    
    /**
     * Giá đơn vị mới cho lot nguồn (nếu updateSourcePrice = true)
     */
    @Schema(description = "New source đơn giá")
    private BigDecimal newSourcePrice;
}

