package com.xdp.inv.dto.response;

/**
 * Interface cho thông tin standard cost của item
 */
public interface StandardCostResponse {
    Long getId();

    String getCode();

    String getSku();

    String getName();

    /**
     * Base unit
     */
    String getUnit();

    /**
     * Loại hàng hóa
     */
    Long getGoodsTypeId();

    /**
     * Xuất xứ
     */
    Long getGoodsOriginId();

    /**
     * Nhóm hàng hóa
     */
    Long getGoodsGroupId();

    /**
     * Thuộc tính hàng hóa
     */
    Long getGoodsPropertyId();

    /**
     * Phương thức tính giá
     */
    String getPricingMethod();

    Double getStandardCost();

    Double getLastCost();
}
