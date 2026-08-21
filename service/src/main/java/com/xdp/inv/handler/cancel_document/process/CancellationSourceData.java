package com.xdp.inv.handler.cancel_document.process;

import com.xdp.inv.dto.response.AccountResponse;
import com.xdp.scm_inv.sdk.dto.*;
import com.xdp.scm_invoice.sdk.dto.ApInvoiceTransactionDTO;
import com.xdp.scm_inv.sdk.utils.StringUtils;

import java.util.List;
import java.util.Map;

/**
 * Dữ liệu nguồn bất biến của một lần hủy, được định danh bằng ID thực tế.
 * Không dùng các map theo code của {@code BasicInfoResponse} cũ vì code không đủ
 * phân biệt site/warehouse/location/lot trong mọi trường hợp.
 *
 * <p>{@code apInvoiceKeyByTransactionId} ánh xạ giao dịch đang hủy về đúng cặp
 * mã GR + ID giao dịch GR, kể cả GI_RET phải lần ngược qua giao dịch nguồn.</p>
 */
public record CancellationSourceData(
        Map<Long, InvHeaderDTO> headers,
        Map<Long, List<InvTransactionDTO>> transactionsByHeader,
        Map<Long, LotMasterDTO> lotsById,
        Map<String, ItemWarehouseDTO> warehousesByIdentity,
        Map<String, ItemSiteDTO> sitesByIdentity,
        Map<Long, List<AccountResponse>> accountsByTransaction,
        Map<String, ApInvoiceTransactionDTO> apInvoicesByGrTransaction,
        Map<Long, String> apInvoiceKeyByTransactionId,
        boolean companyLevel
) {
    public static String warehouseKey(BaseTransactionDTO movement) {
        String inventoryUnit = movement.getUnitBase() == null
                ? movement.getUnit() : movement.getUnitBase();
        return StringUtils.buildKey(inventoryUnit, movement.getItemId(), movement.getSiteId(),
                movement.getWarehouseId(), movement.getLocationId());
    }

    public static String warehouseKey(ItemWarehouseDTO warehouse) {
        return StringUtils.buildKey(warehouse.getUnit(), warehouse.getItemId(), warehouse.getSiteId(),
                warehouse.getWarehouseId(), warehouse.getLocationId());
    }

    public static String siteKey(boolean companyLevel, BaseTransactionDTO movement) {
        String inventoryUnit = movement.getUnitBase() == null
                ? movement.getUnit() : movement.getUnitBase();
        return StringUtils.buildMultiKey(inventoryUnit, movement.getItemId(),
                companyLevel ? 0L : movement.getSiteId());
    }

    public static String siteKey(boolean companyLevel, ItemSiteDTO site) {
        return StringUtils.buildMultiKey(site.getUnit(), site.getItemId(),
                companyLevel ? 0L : site.getSiteId());
    }

    public static String invoiceKey(String grCode, Long grTransactionId) {
        return StringUtils.buildMultiKey(grCode, grTransactionId);
    }
}
