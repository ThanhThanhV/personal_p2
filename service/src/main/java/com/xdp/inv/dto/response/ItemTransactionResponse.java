package com.xdp.inv.dto.response;

import java.math.BigDecimal;
import java.util.Date;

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
     * Khu vuc trong kho
     */
    String getZone();

    String getZoneName();

    /**
     * Ke trong kho
     */
    String getShelf();

    String getShelfName();

    /**
     * Vi tri trong kho (Ke)
     */
    String getLocation();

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

    /**
     * Lấy trạng thái
     */
    String getState();

    String getCreateBy();

    String getUpdateBy();

    Date getCreateDate();

    Date getModifiedDate();

}
