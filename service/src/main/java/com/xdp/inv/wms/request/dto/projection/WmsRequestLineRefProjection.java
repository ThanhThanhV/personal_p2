package com.xdp.inv.wms.request.dto.projection;

import java.math.BigDecimal;

/**
 * Projection đọc dòng yêu cầu WMS kèm mã master-data trong cùng một truy vấn.
 *
 * <p>API tham chiếu dùng projection này để không phải tải entity rồi gọi cache/client
 * cho từng nhóm item, site, kho, vị trí và lô.</p>
 */
public interface WmsRequestLineRefProjection {

    Long getId();

    Long getHeaderId();

    String getHeaderCode();

    Long getPrdOrdId();

    String getPrdOrdCode();

    Long getItemId();

    String getItemCode();

    String getItemName();

    BigDecimal getReqQuantity();

    BigDecimal getExecutedQuantity();

    BigDecimal getCancelledQuantity();

    String getUnit();

    BigDecimal getUnitPrice();

    BigDecimal getAmount();

    Long getSiteId();

    String getSiteCode();

    Long getWarehouseId();

    String getWarehouseCode();

    Long getLocationId();

    String getLocationCode();

    String getLocationName();

    Long getLotId();

    String getLotCode();

    Long getToSiteId();

    String getToSiteCode();

    Long getToWarehouseId();

    String getToWarehouseCode();

    Long getToLocationId();

    String getToLocationCode();

    String getToLocationName();
}
