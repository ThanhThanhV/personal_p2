package com.xdp.scm_inv.sdk.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;

public interface LotInventoryResponse {

    @Schema(description = "Referenced source inventory-transaction ID represented by this lot inventory record")
    Long getTransactionId();

    @Schema(description = "Internal site or branch ID associated with the lot inventory record")
    Long getSiteId();

    String getSiteCode();

    @Schema(description = "Internal warehouse ID associated with the lot inventory record")
    Long getWarehouseId();

    String getWarehouseCode();

    @Schema(description = "Internal warehouse-location ID; null for warehouse-level inventory")
    Long getLocationId();

    @Schema(description = "Internal item ID associated with the lot inventory record")
    Long getItemId();

    String getItemCode();

    @Schema(description = "Internal inventory-header ID associated with this lot inventory record")
    Long getHeaderId();

    String getHeaderCode();

    @Schema(description = "Tenant or company ID that owns this lot inventory record")
    Long getCompanyId();

    @Schema(description = "Internal lot-master ID represented by this inventory record")
    Long getLotId();

    String getLotCode();

    String getUnit();

    BigDecimal getInitQuantity();

    BigDecimal getAvailableQuantity();

    BigDecimal getGrQuantity();

    BigDecimal getGiQuantity();

    BigDecimal getMergeIn();

    BigDecimal getMergeOut();

    BigDecimal getSplitIn();

    BigDecimal getSplitOut();

    BigDecimal getAdjustIn();

    BigDecimal getAdjustOut();

    BigDecimal getTransferIn();

    BigDecimal getTransferOut();

}
