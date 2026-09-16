package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(name = "EligibleLotCatalogResponse",
        description = "Mã lô thủ công có thể chọn cho đúng Item–Site–Warehouse tại thời điểm nghiệp vụ")
public record EligibleLotCatalogResponse(
        @Schema(description = "ID mã lô danh mục") Long catalogId,
        @Schema(description = "Mã lô hiển thị và ghi vào LotMaster") String code,
        @Schema(description = "Tên mã lô") String name,
        @Schema(description = "Bắt đầu hiệu lực, bao gồm") Instant validFrom,
        @Schema(description = "Kết thúc hiệu lực, loại trừ") Instant validTo,
        @Schema(description = "UNUSED: chưa dùng; MATCHED: đúng Warehouse khi không lọc Location; "
                + "WAREHOUSE_MATCHED: đúng Warehouse nhưng chưa có Location; LOCATION_MATCHED: đúng cả Location",
                allowableValues = {"UNUSED", "MATCHED", "WAREHOUSE_MATCHED", "LOCATION_MATCHED"}) String usageStatus,
        @Schema(description = "LotMaster hiện có khi catalog đã bind Warehouse") Long lotId,
        @Schema(description = "Cấp binding khớp sâu nhất", allowableValues = {"WAREHOUSE", "LOCATION"}) String bindingLevel,
        @Schema(description = "ID binding cấp Warehouse; null khi catalog chưa dùng") Long warehouseBindingId,
        @Schema(description = "ID binding cấp Location; chỉ có khi khớp đúng location") Long locationBindingId,
        @Schema(description = "ID Location đã khớp; null nếu không truyền hoặc chưa có binding Location") Long matchedLocationId
) {
    /** Giữ source compatibility cho caller chỉ dùng kết quả cấp Warehouse. */
    public EligibleLotCatalogResponse(Long catalogId, String code, String name,
                                      Instant validFrom, Instant validTo, String usageStatus,
                                      Long lotId, String bindingLevel) {
        this(catalogId, code, name, validFrom, validTo, usageStatus, lotId,
                bindingLevel, null, null, null);
    }
}
