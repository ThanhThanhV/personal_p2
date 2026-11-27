package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "Khả năng quy đổi có hiệu lực cho company trong cid; UI chỉ đọc")
@Deprecated(forRemoval = true)
public record ItemExchangeCapabilitiesResponse(boolean bidirectionalEnabled, boolean inferredReverseEdges,
        boolean validatesAllCycles, int maxPageSize, int quantityScale) {
    public static ItemExchangeCapabilitiesResponse of(boolean enabled) {
        return new ItemExchangeCapabilitiesResponse(enabled, enabled, enabled, 100, 12);
    }
}
