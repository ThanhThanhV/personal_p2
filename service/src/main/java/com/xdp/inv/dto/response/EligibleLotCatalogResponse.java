package com.xdp.inv.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(name = "EligibleLotCatalogResponse",
        description = "Mã lô thủ công có thể chọn cho đúng Item–Site–Warehouse tại thời điểm nghiệp vụ")
public record EligibleLotCatalogResponse(
        @Schema(description = "ID mã lô danh mục")
        Long catalogId,

        @Schema(description = "Mã lô hiển thị và ghi vào LotMaster")
        String code,

        @Schema(description = "Tên mã lô")
        String name,

        @Schema(description = "Bắt đầu hiệu lực, bao gồm")
        Instant validFrom,

        @Schema(description = "Kết thúc hiệu lực, loại trừ")
        Instant validTo,

        @Schema(description = "UNUSED: catalog chưa được dùng; MATCHED: khớp chính xác cấp Warehouse hoặc Warehouse–Location đang hỏi",
                allowableValues = {"UNUSED", "MATCHED"})
        String usageStatus,

        @Schema(description = "LotMaster hiện có của binding khớp chính xác")
        Long lotId,

        @Schema(description = "Cấp binding độc lập", allowableValues = {"WAREHOUSE", "LOCATION"})
        String bindingLevel,

        @Schema(description = "ID binding nếu cấp WAREHOUSE")
        Long warehouseBindingId,

        @Schema(description = "ID binding nếu cấp LOCATION")
        Long locationBindingId,

        @Schema(description = "ID Location của binding LOCATION")
        Long matchedLocationId,

        @Schema(description = "Ngày sản xuất đã khai báo")
        Instant manufacturedAt,

        @Schema(description = "Mốc hết hạn loại trừ")
        Instant expiredAt) {

    public EligibleLotCatalogResponse(Long catalogId, String code, String name,
                                      Instant validFrom, Instant validTo, String usageStatus,
                                      Long lotId, String bindingLevel, Long warehouseBindingId,
                                      Long locationBindingId, Long matchedLocationId) {
        this(catalogId, code, name, validFrom, validTo, usageStatus, lotId, bindingLevel,
                warehouseBindingId, locationBindingId, matchedLocationId, null, null);
    }

    /**
     * Giữ source compatibility cho caller chỉ dùng kết quả cấp Warehouse.
     */
    public EligibleLotCatalogResponse(Long catalogId, String code, String name,
                                      Instant validFrom, Instant validTo, String usageStatus,
                                      Long lotId, String bindingLevel) {
        this(catalogId, code, name, validFrom, validTo, usageStatus, lotId,
                bindingLevel, null, null, null);
    }
}
