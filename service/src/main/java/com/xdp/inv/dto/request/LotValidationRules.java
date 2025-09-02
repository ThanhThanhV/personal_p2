package com.xdp.inv.dto.request;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;


@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LotValidationRules {
    
    /**
     * Yêu cầu các lot phải cùng item
     */
    @Builder.Default
    private boolean sameItemRequired = true;

    /**
     * Yêu cầu các lot phải cùng site
     */
    @Builder.Default
    private boolean sameSiteRequired = false;
    
    /**
     * Yêu cầu các lot phải cùng warehouse
     */
    @Builder.Default
    private boolean sameWarehouseRequired = false;
    
    /**
     * Yêu cầu các lot phải có trạng thái active
     */
    @Builder.Default
    private boolean activeStatusRequired = true;
    
    /**
     * Yêu cầu các lot phải có cùng đơn vị tính
     */
    @Builder.Default
    private boolean sameUnitRequired = false;
    
    /**
     * Cho phép lot có số lượng = 0
     */
    @Builder.Default
    private boolean allowZeroQuantity = false;
    
    /**
     * Cho phép lot có giá = 0
     */
    @Builder.Default
    private boolean allowZeroPrice = false;
    
    /**
     * Yêu cầu xác nhận trước khi thực hiện
     */
    @Builder.Default
    private boolean requireConfirmation = false;
    
    /**
     * Thông báo xác nhận
     */
    private String confirmationMessage;


}

