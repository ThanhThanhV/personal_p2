package com.xdp.inv.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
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
    @Schema(description = "Same vật tư/hàng hóa required")
    private boolean sameItemRequired = true;

    /**
     * Yêu cầu các lot phải cùng site
     */
    @Builder.Default
    @Schema(description = "Same nhà máy required")
    private boolean sameSiteRequired = true;
    
    /**
     * Yêu cầu các lot phải cùng warehouse
     */
    @Builder.Default
    @Schema(description = "Same kho required")
    private boolean sameWarehouseRequired = true;
    
    /**
     * Yêu cầu các lot phải có trạng thái active
     */
    @Builder.Default
    @Schema(description = "Hoạt động trạng thái required")
    private boolean activeStatusRequired = true;
    
    /**
     * Yêu cầu các lot phải có cùng đơn vị tính
     */
    @Builder.Default
    @Schema(description = "Same unit required")
    private boolean sameUnitRequired = false;
    
    /**
     * Cho phép lot có số lượng = 0
     */
    @Builder.Default
    @Schema(description = "Allow zero số lượng")
    private boolean allowZeroQuantity = false;
    
    /**
     * Cho phép lot có giá = 0
     */
    @Builder.Default
    @Schema(description = "Allow zero đơn giá")
    private boolean allowZeroPrice = false;
    
    /**
     * Yêu cầu xác nhận trước khi thực hiện
     */
    @Builder.Default
    @Schema(description = "Require confirmation")
    private boolean requireConfirmation = false;
    
    /**
     * Thông báo xác nhận
     */
    @Schema(description = "Confirmation thông báo")
    private String confirmationMessage;


}

