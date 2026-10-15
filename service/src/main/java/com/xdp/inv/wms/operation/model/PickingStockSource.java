package com.xdp.inv.wms.operation.model;

import com.xdp.lib.exceptions.BusinessException;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;

/** Ma nguon ton duoc luu luc lap ke hoach, giu nguyen khi dispatch va hoan hang. */
public final class PickingStockSource {

    public static final String ITEM_LOCATION = "ITEM_LOCATION";
    public static final String OFFICIAL_STOCK = "OFFICIAL_STOCK";

    private PickingStockSource() {
    }

    /** Du lieu cu chua co marker duoc doc la ton vi tri; ma la phai bao loi. */
    public static String normalize(String source) {
        if (source == null) {
            return ITEM_LOCATION;
        }
        if (!ITEM_LOCATION.equals(source) && !OFFICIAL_STOCK.equals(source)) {
            throw new BusinessException(ApplicationConstants.ValidationCode.invalid_request);
        }
        return source;
    }

    public static boolean isOfficial(String source) {
        return OFFICIAL_STOCK.equals(normalize(source));
    }
}
