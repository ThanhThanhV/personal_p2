package com.xdp.inv.wms.request.dto.projection;

import java.math.BigDecimal;

/**
 * Dòng yêu cầu WMS giữ nguyên ID, lượng và giá dạng BigDecimal.
 * Repository chỉ đọc nghiệp vụ; WmsEnrichmentService bổ sung metadata từ MD theo batch.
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
