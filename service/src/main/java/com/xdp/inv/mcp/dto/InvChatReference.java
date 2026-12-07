package com.xdp.inv.mcp.dto;

import com.xdp.inv.mcp.dto.InvChatDocument.Execution;
import com.xdp.inv.mcp.dto.InvChatDocument.Summary;

import java.time.Instant;
import java.util.Set;

/**
 * Liên kết được lưu tại Kho; không công bố dữ liệu/giá của header GR tại PO.
 */
public record InvChatReference(
        Instant queriedAt, String grCode, Set<String> siteCodes, Set<String> warehouseCodes,
        InvChatPage<Receipt> receipts
) {
    public record Receipt(Summary header, Execution execution) {
    }
}
