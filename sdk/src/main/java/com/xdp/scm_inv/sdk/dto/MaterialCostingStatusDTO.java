package com.xdp.scm_inv.sdk.dto;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * Trang thai tinh gia von NVL cua 1 ky - dung cho gate B3.1 (cum Gia thanh mrp-service, xem
 * MaterialCostingGateway). Phuong phap gia von gio cau hinh THEO TUNG NVL (Item.pricingMethod),
 * KHONG con 1 {@code PricingConfig} chung cho ca company/ky nua - {@code pricingMethod} o day la
 * ket qua xet TREN TAP NVL cua company ("AVERAGE_PERIOD" neu co it nhat 1 NVL dang dung binh quan
 * gia quyen thang, null neu khong co NVL nao dung), KHONG con phai 1 config rieng cua ky.
 */
@Data
@Builder
@AllArgsConstructor
@NoArgsConstructor
public class MaterialCostingStatusDTO {
    /** "AVERAGE_PERIOD" neu company co it nhat 1 NVL dang dung binh quan gia quyen thang, null neu khong - xem javadoc class. */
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
