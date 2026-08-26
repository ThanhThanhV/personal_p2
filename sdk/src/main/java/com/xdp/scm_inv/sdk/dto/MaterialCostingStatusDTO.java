package com.xdp.scm_inv.sdk.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Trang thai tinh gia von NVL cua 1 ky - dung cho gate B3.1 (cum Gia thanh mrp-service, xem
 * MaterialCostingGateway). {@code pricingMethod} giu nguyen ma phuong phap cua scm-inv-service
 * (vd "PERIODIC_AVERAGE" - xem ApplicationConstants.PricingMethod); mrp-service tu quy doi sang ten
 * goi trong SRS gia thanh ("WEIGHTED_AVG_MONTH") o phia gateway, KHONG doi ten o day.
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class MaterialCostingStatusDTO {
    /** Phuong phap gia von hieu luc cua ky (config avgMethod) - null neu chua co config cho ky. */
    private String pricingMethod;

    /**
     * Ma NVL (itemCode) xuat trong ky nhung CHUA co don gia xuat - rong = da tinh xong het.
     * Truong hop pricing run CHUA CHAY LAN NAO cho ky (chua co PricingRun) - vi KHONG the liet ke
     * tung ma NVL cu the (chua chay nen chua biet NVL nao co van de), tra ve 1 phan tu sentinel
     * duy nhat {@link #NO_RUN_SENTINEL} de gate B3.1 van chan dung (an toan hon la bo qua).
     */
    private List<String> missingUnitCostItemCodes;

    public static final String NO_RUN_SENTINEL = "(chua chay tinh gia binh quan gia quyen thang cho ky nay)";
}
