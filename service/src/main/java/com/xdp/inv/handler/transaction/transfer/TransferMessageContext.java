package com.xdp.inv.handler.transaction.transfer;

import com.xdp.lib.utils.MessageContext;
import com.xdp.scm_inv.sdk.dto.InvTransactionDTO;

/**
 * Nhãn nghiệp vụ dùng chung cho lỗi lưu/import và gửi duyệt, không hiển thị ID nội bộ.
 */
public final class TransferMessageContext {
    private TransferMessageContext() {
    }

    public static String describe(InvTransactionDTO row) {
        if (row == null) {
            return MessageContext.getMessage("inv_transaction.transfer.current_line");
        }
        String item = label(row.getItemCode(), row.getItemName());
        String source = storage(row.getSiteCode(), row.getWarehouseCode(), row.getLocationCode());
        String target = storage(row.getToSiteCode(), row.getToWarehouseCode(), row.getToLocationCode());
        return MessageContext.getMessage("inv_transaction.transfer.line_context",
                new Object[]{item, source, target});
    }

    private static String storage(String site, String warehouse, String location) {
        String result = MessageContext.getMessage("inv_transaction.transfer.storage_context",
                new Object[]{text(site), text(warehouse)});
        if (location != null && !location.isBlank()) {
            result += MessageContext.getMessage("inv_transaction.transfer.location_context",
                    new Object[]{location});
        }
        return result;
    }

    private static String label(String code, String name) {
        return name == null || name.isBlank() ? text(code) : text(code) + " (" + name + ")";
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? "?" : value;
    }
}
