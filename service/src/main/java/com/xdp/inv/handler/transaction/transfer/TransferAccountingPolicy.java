package com.xdp.inv.handler.transaction.transfer;

import com.xdp.inv.service.SiteService;
import com.xdp.md.sdk.dto.SiteDTO;
import com.xdp.scm_inv.sdk.utils.ApplicationConstants;

import java.util.Map;
import java.util.Objects;

/**
 * Quy tắc xác định ranh giới hạch toán của một dòng điều chuyển.
 */
public final class TransferAccountingPolicy {

    private TransferAccountingPolicy() {
    }

    /**
     * Chỉ điều chuyển khác nhà máy mới làm thay đổi phạm vi kế toán và phải post GL.
     * Điều chuyển giữa kho/vị trí trong cùng nhà máy vẫn ghi nhận tồn, lô và lịch sử
     * nhưng không sinh inv_accounting.
     */
    public static boolean requiresPosting(Long sourceSiteId, Long targetSiteId) {
        return sourceSiteId != null
                && targetSiteId != null
                && !Objects.equals(sourceSiteId, targetSiteId);
    }

    /**
     * Giá 0 chỉ hợp lệ với NO_COST hoặc khi cả hai nhà máy chỉ quản lý số lượng.
     */
    public static boolean allowsZeroValue(
            String pricingMethod, Long sourceSiteId, Long targetSiteId, Map<Long, SiteDTO> sites
    ) {
        return ApplicationConstants.PricingMethod.NO_COST.getValue().equals(
                ApplicationConstants.PricingMethod.canonicalValue(pricingMethod))
                || (sourceSiteId != null && targetSiteId != null
                && quantityOnly(sites.get(sourceSiteId)) && quantityOnly(sites.get(targetSiteId)));
    }

    private static boolean quantityOnly(SiteDTO site) {
        return site != null
                && SiteService.hasManageType(site.getConfig(), ApplicationConstants.ManageType.QUANTITY.key())
                && !SiteService.hasManageType(site.getConfig(), ApplicationConstants.ManageType.PRICE.key());
    }
}
