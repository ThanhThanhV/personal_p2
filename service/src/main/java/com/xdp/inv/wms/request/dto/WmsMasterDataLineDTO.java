package com.xdp.inv.wms.request.dto;

/**
 * Hợp đồng chung cho response line cần trả đồng thời ID và mã master data.
 */
public interface WmsMasterDataLineDTO {

    Long getItemId();

    void setItemCode(String itemCode);

    void setItemName(String itemName);

    Long getSiteId();

    void setSiteCode(String siteCode);

    Long getWarehouseId();

    void setWarehouseCode(String warehouseCode);

    Long getLocationId();

    void setLocationCode(String locationCode);

    Long getLotId();

    void setLotCode(String lotCode);
}
