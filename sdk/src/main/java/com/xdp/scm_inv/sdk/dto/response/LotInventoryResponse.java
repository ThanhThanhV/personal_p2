package com.xdp.scm_inv.sdk.dto.response;

public interface LotInventoryResponse {

    Long getTransactionId();

    String getSiteCode();

    String getWarehouseCode();

    String getItemCode();

    Long getHeaderId();

    String getHeaderCode();

    Long getCompanyId();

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
