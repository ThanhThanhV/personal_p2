package com.xdp.inv.dto.response;

import com.xdp.inv.model.LotCatalog;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.Instant;

@Schema(name = "LotCatalogResponse", description = "Thông tin danh mục mã lô thủ công")
public record LotCatalogResponse(
        @Schema(description = "ID mã lô danh mục") Long id,
        @Schema(description = "Mã ghi vào LotMaster", example = "FG-2026-09") String code,
        @Schema(description = "Tên hiển thị") String name,
        @Schema(description = "Mô tả hoặc ghi chú") String description,
        @Schema(description = "Bắt đầu hiệu lực, bao gồm") Instant validFrom,
        @Schema(description = "Kết thúc hiệu lực, loại trừ") Instant validTo,
        @Schema(description = "Thời điểm sản xuất") Instant manufacturedAt,
        @Schema(description = "Thời điểm hết hạn") Instant expiredAt,
        @Schema(description = "Trạng thái vòng đời",
                allowableValues = {"DRAFT", "ACTIVE", "CLOSED", "INACTIVE"}) String state,
        @Schema(description = "Trạng thái bản ghi: 1 hoạt động, 0 ngừng hoạt động") Integer status,
        @Schema(description = "Thời điểm tạo") Instant createDate,
        @Schema(description = "Người tạo") String createBy,
        @Schema(description = "Thời điểm cập nhật") Instant modifiedDate,
        @Schema(description = "Người cập nhật") String updateBy
) {
    public static LotCatalogResponse from(LotCatalog entity) {
        return new LotCatalogResponse(entity.getId(), entity.getCode(), entity.getName(), entity.getDescription(),
                entity.getValidFrom(), entity.getValidTo(), entity.getManufacturedAt(), entity.getExpiredAt(),
                entity.getState(), entity.getStatus(), entity.getCreateDate(), entity.getCreateBy(),
                entity.getModifiedDate(), entity.getUpdateBy());
    }
}
