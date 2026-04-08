package com.xdp.scm_inv.sdk.dto.response;

public interface LotInventoryResponse {

    Long getTransactionId();

    Long getSiteId();

    Long getWarehouseId();

    Long getItemId();

    Long getHeaderId();

    String getHeaderCode();

    Long getCompanyId();

    Long getLotId();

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
