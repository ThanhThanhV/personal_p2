package com.xdp.scm_inv.sdk.dto.response;

import java.math.BigDecimal;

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
