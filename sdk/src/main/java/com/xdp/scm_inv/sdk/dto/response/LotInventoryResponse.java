package com.xdp.scm_inv.sdk.dto.response;

public interface LotInventoryResponse {

    Long getTransactionId();

    @Deprecated
    Long getSiteId();
    String getSiteCode();

    @Deprecated
    Long getWarehouseId();
    String getWarehouseCode();

    @Deprecated
    Long getItemId();
    String getItemCode();

    Long getHeaderId();

    String getHeaderCode();

    Long getCompanyId();

    @Deprecated
    Long getLotId();
    String getLotCode();

    String getUnit();

    Double getInitQuantity();

    Double getAvailableQuantity();

    Double getGrQuantity();

    Double getGiQuantity();

    Double getMergeIn();

    Double getMergeOut();

    Double getSplitIn();

    Double getSplitOut();

    Double getAdjustIn();

    Double getAdjustOut();

    Double getTransferIn();

    Double getTransferOut();

}
