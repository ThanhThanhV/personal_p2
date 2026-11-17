package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.util.List;

@Schema(name = "ItemExchangeAvailableUnitsResponse", description = "Danh sách đơn vị đang dùng được của Item")
@Deprecated(forRemoval = true)
public record ItemExchangeAvailableUnitsResponse(
        @Schema(description = "ID hàng hóa", example = "101") Long itemId,
        @Schema(description = "Danh sách mã đơn vị đã chuẩn hóa", example = "[\"BOX\",\"EA\"]") List<String> units
) {
}
