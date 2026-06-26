package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;
import com.fasterxml.jackson.annotation.JsonRawValue;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * Interface cho response của ItemTransaction
 */
public interface ItemTransactionResponse {

    /**
     * Lấy ID của transaction
     */
    Long getId();

    Long getRefId();

    String getRefCode();

    String getRefHeaderCode();

    /**
     * Lấy ID của item
     */
    Long getItemId();

    Long getInvHeaderId();

    /**
     * Lấy tên của item
     */
    String getItemName();

    /**
     * Lấy mã của item
     */
    String getItemCode();

    /**
     * Phuong thuc tinh gia
     */
    String getItemPricingMethod();

    Long getSiteId();

    Long getWarehouseId();

    /**
     * Lấy ID của site nguồn
     */
    // Long getFromSite();

    /**
     * Lấy ID của warehouse nguồn
     */
    // Long getFromWarehouse();

    /**
     * Lấy ID của site đích
     */
    // Long getToSite();

    /**
     * Lấy ID của warehouse đích
     */
    // Long getToWarehouse();

    /**
     * ID cua Vi tri trong Kho
     */
    Long getLocationId();

    /**
     * Ma cua Vi tri trong Kho
     */
    String getLocationCode();

    /**
     * Loai cua Vi tri trong Kho
     */
    String getLocationType();

    String getLotId();

    String getLotCode();

    Long getCoaId();

    Long getSobId();

    String getDebit();

    String getCredit();

    /**
     * Lấy số lượng
     */
    Double getQuantity();

    /**
     * Lấy đơn vị
     */
    String getUnit();

    /**
     * Lấy đơn giá
     */
    Double getUnitCost();

    /**
     * Lấy tổng tiền (unitCost * quantity)
     */
    BigDecimal getTotalAmount();

    // Gia tri chenh lech dung cho Dieu chinh
    BigDecimal getAdjustDiffAmount();

    /**
     * Lấy trạng thái
     */
    String getState();

    String getDescription();

    String getCreateBy();

    String getUpdateBy();

    Instant getCreateDate();

    Instant getModifiedDate();

    @JsonRawValue
    String getLotInfo();

    @JsonRawValue
    String getExchanges();

    @JsonRawValue
    String getInfoExchanges();

}
