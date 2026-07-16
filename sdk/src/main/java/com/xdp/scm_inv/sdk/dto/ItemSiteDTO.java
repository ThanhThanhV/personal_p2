package com.xdp.scm_inv.sdk.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.*;
import lombok.experimental.FieldDefaults;
import lombok.experimental.SuperBuilder;
import org.apache.commons.lang3.ObjectUtils;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;

@Setter
@Getter
@SuperBuilder
@NoArgsConstructor
@AllArgsConstructor
@FieldDefaults(level = AccessLevel.PRIVATE)
// Hang hoa tai Nha may
public class ItemSiteDTO extends XDPBaseDTO {

    @Schema(description = "ID nhà máy / chi nhánh")
    Long siteId;

    @Schema(description = "Mã nhà máy / chi nhánh")
    String siteCode;

    @Schema(description = "Loại số lượng tồn kho", example = "available")
    String type; // Type tu LOT (available, po, so, etc.)

    @Schema(description = "Đơn vị tính giao dịch")
    String unit;

    @Schema(description = "Số lượng tồn kho khả dụng (Available)")
    BigDecimal available;

    @Schema(description = "Last giá vốn")
    BigDecimal lastCost;

    @Schema(description = "Average giá vốn")
    BigDecimal averageCost;

    @Schema(description = "Giá tiêu chuẩn")
    BigDecimal standardCost;

    @Schema(description = "Đơn giá vốn vật tư")
    BigDecimal unitCost;

    @Schema(description = "Mô tả / Ghi chú")
    String description;

    @Schema(description = "ID vật tư / hàng hóa")
    Long itemId;

    @Schema(description = "Mã vật tư / hàng hóa")
    String itemCode;

    @Schema(description = "Tên vật tư / hàng hóa")
    String itemName;

    @Schema(description = "ID nhóm hàng hóa")
    Long goodsGroupId;

    @Schema(description = "ID loại hàng hóa")
    Long goodsTypeId;

    public ItemSiteDTO(Long id, Long siteId, Long itemId,
                       String siteCode, String itemCode, String itemName, String type, String unit,
                       BigDecimal available, BigDecimal lastCost, BigDecimal averageCost,
                       BigDecimal standardCost, BigDecimal unitCost, String description,
                       Long goodsGroupId, Long goodsTypeId,
                       Long companyId, Instant createDate, String createBy, Instant modifiedDate,
                       String updateBy, Long version, Integer status) {
        this.id = id;
        this.siteId = siteId;
        this.itemId = itemId;
        this.siteCode = siteCode;
        this.itemCode = itemCode;
        this.type = type;
        this.unit = unit;
        this.available = available;
        this.lastCost = lastCost;
        this.averageCost = averageCost;
        this.standardCost = standardCost;
        this.unitCost = unitCost;
        this.description = description;
        this.itemName = itemName;
        this.goodsGroupId = goodsGroupId;
        this.goodsTypeId = goodsTypeId;
        // Info Audit
        setAuditFields(companyId, createDate, createBy, modifiedDate, updateBy, version, status);
    }

    public static Map<String, Object> buildOldData(ItemSiteDTO dto) {
        if (ObjectUtils.isEmpty(dto)) {
            return Map.of();
        }

        Map<String, Object> oldData = new HashMap<>();

        // Them vao History cu
        oldData.put("id", dto.getId());
        oldData.put("available", dto.getAvailable());
        oldData.put("lastCost", dto.getLastCost());
        oldData.put("averageCost", dto.getAverageCost());
        oldData.put("standardCost", dto.getStandardCost());

        return oldData;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof ItemSiteDTO that)) return false;
        return Objects.equals(unit, that.unit)
                && Objects.equals(itemCode, that.itemCode)
                && Objects.equals(siteCode, that.siteCode);
    }

    @Override
    public int hashCode() {
        return Objects.hash(unit, itemCode, siteCode);
    }

}
